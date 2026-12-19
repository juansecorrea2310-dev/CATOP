package com.catop.puente;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Puente: conexión Bluetooth clásica (SPP) con la estación o el GNSS, y un servidor
 * WebSocket en 127.0.0.1:47800 para que CaTop (en Chrome) lea y escriba los datos.
 */
public class PuenteService extends Service {
    public static final int PUERTO = 47800;
    static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");

    // estado visible para la pantalla
    public static volatile String estado = "Sin equipo";
    public static volatile String nombre = "";
    public static volatile String direccion = "";
    public static volatile boolean conectado = false;
    public static volatile int clientes = 0;
    public static volatile boolean activo = false;

    private ServerSocket server;
    private BluetoothSocket bt;
    private OutputStream btOut;
    private final List<Cliente> lista = new ArrayList<>();
    private PowerManager.WakeLock wl;
    private Thread hiloBt;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "parar".equals(intent.getAction())) { parar(); return START_NOT_STICKY; }
        activo = true;
        primerPlano();
        if (server == null) iniciarServidor();
        String addr = intent != null ? intent.getStringExtra("addr") : null;
        if (addr != null) conectarBt(addr);
        return START_STICKY;
    }

    private void primerPlano() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel("puente", "CaTop Bluetooth", NotificationManager.IMPORTANCE_LOW));
        Intent abrir = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, abrir, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "puente") : new Notification.Builder(this);
        Notification n = b.setContentTitle("CaTop Bluetooth").setContentText(estado + (nombre.isEmpty() ? "" : " · " + nombre))
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentIntent(pi).setOngoing(true).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(1, n);
        } catch (Exception e) { /* sin permiso: sigue sin notificación */ }
        if (wl == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "catop:puente");
            wl.acquire();
        }
    }

    private void ponerEstado(String e) {
        estado = e;
        try { primerPlano(); } catch (Exception ignored) {}
        difundirEstado();
    }

    // ---------------- Bluetooth ----------------
    private synchronized void cerrarBt() {
        conectado = false;
        try { if (bt != null) bt.close(); } catch (IOException ignored) {}
        bt = null; btOut = null;
    }

    private void conectarBt(final String addr) {
        cerrarBt();
        direccion = addr;
        hiloBt = new Thread(() -> {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) { ponerEstado("El Bluetooth del celular está apagado"); return; }
            BluetoothDevice dev;
            try { dev = ad.getRemoteDevice(addr); nombre = dev.getName() != null ? dev.getName() : addr; }
            catch (SecurityException e) { ponerEstado("Falta el permiso de Bluetooth"); return; }
            ponerEstado("Conectando…");
            BluetoothSocket s = null;
            String err = "";
            for (int intento = 0; intento < 3 && s == null; intento++) {
                try {
                    try { ad.cancelDiscovery(); } catch (SecurityException ignored) {}
                    BluetoothSocket t;
                    if (intento == 0) t = dev.createRfcommSocketToServiceRecord(SPP);
                    else if (intento == 1) t = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                    else { Method m = dev.getClass().getMethod("createRfcommSocket", int.class); t = (BluetoothSocket) m.invoke(dev, 1); }
                    t.connect();
                    s = t;
                } catch (Exception e) { err = e.getMessage() != null ? e.getMessage() : e.toString(); }
            }
            if (s == null) { ponerEstado("No se pudo conectar: " + err); return; }
            synchronized (this) {
                bt = s;
                try { btOut = s.getOutputStream(); } catch (IOException e) { ponerEstado("Error: " + e.getMessage()); return; }
                conectado = true;
            }
            ponerEstado("Conectado");
            byte[] buf = new byte[2048];
            try {
                InputStream in = s.getInputStream();
                for (;;) {
                    int n = in.read(buf);
                    if (n < 0) break;
                    if (n > 0) difundirDatos(buf, n);
                }
            } catch (IOException ignored) {}
            if (bt == s) { cerrarBt(); ponerEstado("Se perdió la conexión con " + nombre); }
        });
        hiloBt.start();
    }

    private void escribirBt(byte[] datos) {
        OutputStream o = btOut;
        if (o == null) return;
        try { o.write(datos); o.flush(); } catch (IOException e) { cerrarBt(); ponerEstado("Se perdió la conexión con " + nombre); }
    }

    // ---------------- Servidor WebSocket ----------------
    private void iniciarServidor() {
        new Thread(() -> {
            try {
                server = new ServerSocket();
                server.setReuseAddress(true);
                server.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), PUERTO));
                while (!server.isClosed()) {
                    Socket c = server.accept();
                    new Thread(() -> atender(c)).start();
                }
            } catch (IOException e) { estado = "No se pudo abrir el puerto " + PUERTO + ": " + e.getMessage(); }
        }).start();
    }

    private static String leerLinea(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) { if (c == '\n') break; if (c != '\r') b.write(c); if (b.size() > 8192) break; }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("ISO-8859-1");
    }

    private void atender(Socket s) {
        try {
            s.setTcpNoDelay(true);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            String primera = leerLinea(in);
            if (primera == null) { s.close(); return; }
            String clave = null, l;
            while ((l = leerLinea(in)) != null && !l.isEmpty()) {
                int k = l.indexOf(':');
                if (k > 0 && l.substring(0, k).trim().equalsIgnoreCase("Sec-WebSocket-Key")) clave = l.substring(k + 1).trim();
            }
            String cors = "Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Private-Network: true\r\nAccess-Control-Allow-Headers: *\r\n";
            if (clave == null) { // petición HTTP normal: estado en JSON (y respuesta a preflight)
                byte[] cuerpo = estadoJson().getBytes(StandardCharsets.UTF_8);
                String h = "HTTP/1.1 200 OK\r\n" + cors + "Content-Type: application/json\r\nContent-Length: " + cuerpo.length + "\r\nConnection: close\r\n\r\n";
                out.write(h.getBytes(StandardCharsets.ISO_8859_1)); out.write(cuerpo); out.flush(); s.close(); return;
            }
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            String acc = Base64.encodeToString(sha.digest((clave + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.ISO_8859_1)), Base64.NO_WRAP);
            String h = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acc + "\r\n\r\n";
            out.write(h.getBytes(StandardCharsets.ISO_8859_1)); out.flush();
            Cliente cl = new Cliente(s, out);
            synchronized (lista) { lista.add(cl); clientes = lista.size(); }
            cl.enviar(1, estadoJson().getBytes(StandardCharsets.UTF_8));
            leerFrames(in, cl);
        } catch (Exception ignored) {
        } finally {
            synchronized (lista) {
                for (int i = lista.size() - 1; i >= 0; i--) if (lista.get(i).s == s) lista.remove(i);
                clientes = lista.size();
            }
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private void leerFrames(InputStream in, Cliente cl) throws IOException {
        ByteArrayOutputStream frag = new ByteArrayOutputStream();
        for (;;) {
            int b0 = in.read(), b1 = in.read();
            if (b0 < 0 || b1 < 0) return;
            int op = b0 & 0x0F;
            boolean fin = (b0 & 0x80) != 0, masc = (b1 & 0x80) != 0;
            long len = b1 & 0x7F;
            if (len == 126) len = (in.read() << 8) | in.read();
            else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
            byte[] m = new byte[4];
            if (masc) leerTodo(in, m);
            if (len > 1 << 20) return;
            byte[] p = new byte[(int) len];
            leerTodo(in, p);
            if (masc) for (int i = 0; i < p.length; i++) p[i] ^= m[i & 3];
            if (op == 8) { cl.enviar(8, new byte[0]); return; }
            if (op == 9) { cl.enviar(10, p); continue; }
            if (op == 10) continue;
            frag.write(p);
            if (!fin) continue;
            byte[] datos = frag.toByteArray(); frag.reset();
            if (op == 1 || op == 0 || op == 2) {
                String t = op == 1 ? new String(datos, StandardCharsets.UTF_8) : null;
                if (t != null && t.startsWith("{\"cmd\"")) { orden(t, cl); continue; }
                escribirBt(datos);
            }
        }
    }

    private void orden(String t, Cliente cl) {
        if (t.contains("\"estado\"")) cl.enviar(1, estadoJson().getBytes(StandardCharsets.UTF_8));
        else if (t.contains("\"reconectar\"") && !direccion.isEmpty()) conectarBt(direccion);
    }

    private static void leerTodo(InputStream in, byte[] b) throws IOException {
        int o = 0;
        while (o < b.length) { int n = in.read(b, o, b.length - o); if (n < 0) throw new IOException("fin"); o += n; }
    }

    private static String js(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    private String estadoJson() {
        return "{\"tipo\":\"estado\",\"app\":\"CaTop Bluetooth\",\"version\":1,\"conectado\":" + conectado
                + ",\"nombre\":\"" + js(nombre) + "\",\"estado\":\"" + js(estado) + "\"}";
    }

    private void difundirEstado() {
        byte[] j = estadoJson().getBytes(StandardCharsets.UTF_8);
        List<Cliente> c;
        synchronized (lista) { c = new ArrayList<>(lista); }
        for (Cliente x : c) x.enviar(1, j);
    }

    private void difundirDatos(byte[] b, int n) {
        byte[] d = new byte[n];
        System.arraycopy(b, 0, d, 0, n);
        List<Cliente> c;
        synchronized (lista) { c = new ArrayList<>(lista); }
        for (Cliente x : c) x.enviar(2, d);
    }

    static class Cliente {
        final Socket s; final OutputStream out;
        Cliente(Socket s, OutputStream out) { this.s = s; this.out = out; }
        synchronized void enviar(int op, byte[] p) {
            try {
                ByteArrayOutputStream f = new ByteArrayOutputStream();
                f.write(0x80 | op);
                if (p.length < 126) f.write(p.length);
                else if (p.length < 65536) { f.write(126); f.write(p.length >> 8); f.write(p.length & 0xFF); }
                else { f.write(127); for (int i = 7; i >= 0; i--) f.write((int) ((long) p.length >> (8 * i)) & 0xFF); }
                f.write(p);
                out.write(f.toByteArray()); out.flush();
            } catch (IOException e) { try { s.close(); } catch (IOException ignored) {} }
        }
    }

    private void parar() {
        cerrarBt();
        nombre = ""; direccion = ""; estado = "Sin equipo";
        difundirEstado();
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        server = null;
        if (wl != null && wl.isHeld()) wl.release();
        wl = null;
        activo = false;
        stopForeground(true);
        stopSelf();
    }

    @Override public void onDestroy() {
        cerrarBt();
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        if (wl != null && wl.isHeld()) wl.release();
        activo = false;
        super.onDestroy();
    }
}
