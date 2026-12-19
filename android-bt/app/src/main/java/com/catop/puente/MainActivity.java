package com.catop.puente;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    static final String URL_CATOP = "https://juansecorrea2310-dev.github.io/CATOP/";
    private LinearLayout lista;
    private TextView est;
    private final Handler h = new Handler(Looper.getMainLooper());
    private String ultimo = "";

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#FBFAF3"));
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setPadding(dp(18), dp(22), dp(18), dp(24));
        sv.addView(raiz);

        TextView t = new TextView(this);
        t.setText("CaTop Bluetooth");
        t.setTextSize(24); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(Color.parseColor("#14222E"));
        raiz.addView(t);
        TextView sub = new TextView(this);
        sub.setText("Conecta la estación total o el receptor GNSS por Bluetooth y pasa los datos a CaTop. Úsala en los celulares donde CaTop no encuentra el equipo.");
        sub.setTextSize(15); sub.setTextColor(Color.parseColor("#4A5560")); sub.setPadding(0, dp(6), 0, dp(14));
        raiz.addView(sub);

        est = new TextView(this);
        est.setTextSize(17); est.setPadding(dp(14), dp(12), dp(14), dp(12));
        raiz.addView(est);

        TextView l = new TextView(this);
        l.setText("1. Toca el equipo (debe estar vinculado en Ajustes › Bluetooth):");
        l.setTextSize(15); l.setTypeface(Typeface.DEFAULT_BOLD); l.setPadding(0, dp(18), 0, dp(8)); l.setTextColor(Color.parseColor("#14222E"));
        raiz.addView(l);
        lista = new LinearLayout(this); lista.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(lista);

        TextView l2 = new TextView(this);
        l2.setText("2. Abre CaTop y toca «Conectar con la app CaTop Bluetooth».");
        l2.setTextSize(15); l2.setTypeface(Typeface.DEFAULT_BOLD); l2.setPadding(0, dp(18), 0, dp(8)); l2.setTextColor(Color.parseColor("#14222E"));
        raiz.addView(l2);
        raiz.addView(boton("Abrir CaTop", true, v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(URL_CATOP)))));
        raiz.addView(boton("Actualizar lista de equipos", false, v -> llenar()));
        raiz.addView(boton("Desconectar y cerrar", false, v -> {
            Intent i = new Intent(this, PuenteService.class); i.setAction("parar"); startService(i);
        }));
        TextView n = new TextView(this);
        n.setText("Deja esta app abierta o en segundo plano mientras trabajas: la notificación «CaTop Bluetooth» indica que la conexión sigue activa. Si Chrome pregunta si CaTop puede acceder a dispositivos de la red local, toca Permitir.");
        n.setTextSize(13); n.setTextColor(Color.parseColor("#4A5560")); n.setPadding(0, dp(16), 0, 0);
        raiz.addView(n);
        setContentView(sv);
        permisos();
    }

    private Button boton(String texto, boolean principal, View.OnClickListener cl) {
        Button b = new Button(this);
        b.setText(texto); b.setAllCaps(false); b.setTextSize(16);
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(12));
        if (principal) { g.setColor(Color.parseColor("#14222E")); b.setTextColor(Color.WHITE); }
        else { g.setColor(Color.WHITE); g.setStroke(dp(2), Color.parseColor("#14222E")); b.setTextColor(Color.parseColor("#14222E")); }
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        lp.topMargin = dp(10); b.setLayoutParams(lp);
        b.setOnClickListener(cl);
        return b;
    }

    private void permisos() {
        List<String> p = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) p.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) p.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!p.isEmpty()) requestPermissions(p.toArray(new String[0]), 1); else llenar();
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { llenar(); }

    private void llenar() {
        lista.removeAllViews();
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null) { aviso("Este celular no tiene Bluetooth."); return; }
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            aviso("Falta el permiso «Dispositivos cercanos». Dalo en Ajustes › Aplicaciones › CaTop Bluetooth › Permisos.");
            lista.addView(boton("Pedir permiso otra vez", false, v -> permisos()));
            return;
        }
        if (!ad.isEnabled()) { aviso("El Bluetooth está apagado. Enciéndelo y toca «Actualizar lista de equipos»."); return; }
        Set<BluetoothDevice> s = ad.getBondedDevices();
        if (s == null || s.isEmpty()) { aviso("No hay equipos vinculados. Ve a Ajustes › Bluetooth y vincula la estación (PIN 0000 o 1234)."); return; }
        for (BluetoothDevice d : s) {
            final String addr = d.getAddress();
            String nom = d.getName() != null ? d.getName() : addr;
            Button b = boton(nom + "   ·   " + addr, false, v -> {
                Intent i = new Intent(this, PuenteService.class); i.putExtra("addr", addr);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            });
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START); b.setPadding(dp(14), 0, dp(14), 0);
            lista.addView(b);
        }
    }

    private void aviso(String t) {
        TextView v = new TextView(this); v.setText(t); v.setTextSize(15); v.setTextColor(Color.parseColor("#8A3B12")); v.setPadding(0, dp(4), 0, dp(4));
        lista.addView(v);
    }

    private final Runnable tick = new Runnable() { @Override public void run() { pintar(); h.postDelayed(this, 700); } };

    private void pintar() {
        String s = PuenteService.estado + (PuenteService.nombre.isEmpty() ? "" : "\n" + PuenteService.nombre)
                + (PuenteService.conectado ? "\nCaTop conectado: " + (PuenteService.clientes > 0 ? "sí" : "todavía no") : "");
        if (s.equals(ultimo)) return;
        ultimo = s;
        est.setText(s);
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(12));
        g.setColor(Color.parseColor(PuenteService.conectado ? "#D8F0DF" : "#F3E8D6"));
        est.setBackground(g);
        est.setTextColor(Color.parseColor("#14222E"));
    }

    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }
}
