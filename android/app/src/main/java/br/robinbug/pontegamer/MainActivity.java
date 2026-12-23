package br.robinbug.pontegamer;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;

import org.json.JSONObject;

import java.net.InetAddress;
import java.util.Locale;

import static br.robinbug.pontegamer.Ui.*;

public class MainActivity extends Activity {
    private static final int PEDIDO_VPN = 7;
    private static final String PACOTE_STREAMING = "br.controle.stream";

    private Dados dados;
    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout conteudo;
    private final Runnable ouvinte = () -> h.post(this::atualizar);
    private final Runnable relogio = new Runnable() {
        @Override public void run() { atualizar(); h.postDelayed(this, 1000); }
    };

    // elementos atualizados ao vivo
    private TextView faseBadge, faseDetalhe, ipGrande, ipNota;
    private LinearLayout btnLigar;
    private TextView btnLigarTitulo, btnLigarSub;
    private Button btnCopiar, btnAbrirStreaming;
    private TextView vAcessivel, vConexao, vVia, vLatencia, vLatCarga, vPerda, vTransmissor, vRede, vHandshake;
    private TextView resultadoTeste, resultadoMtu;
    private boolean testando;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.iniciar(this);
        dados = new Dados(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout raiz = coluna(this);
        raiz.setPadding(dp(16), dp(10), dp(16), dp(24));
        sv.addView(raiz);
        raiz.addView(cabecalho());
        conteudo = coluna(this);
        raiz.addView(conteudo);
        raiz.addView(marca());
        setContentView(sv);
        montar();
        tratarIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        tratarIntent(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        PonteService.ouvintes.add(ouvinte);
        h.post(relogio);
    }

    @Override
    protected void onPause() {
        PonteService.ouvintes.remove(ouvinte);
        h.removeCallbacks(relogio);
        super.onPause();
    }

    private void tratarIntent(Intent i) {
        if (i != null && i.getData() != null && "pontegamer".equals(i.getData().getScheme())) {
            String s = i.getData().toString();
            i.setData(null);
            parearCom(() -> Pareamento.doQr(s));
        }
    }

    // ------------------------------------------------------------------ montagem

    private View cabecalho() {
        LinearLayout l = linha(this);
        l.setPadding(0, dp(6), 0, dp(10));
        l.addView(new Logo(this), new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout t = coluna(this);
        t.setPadding(dp(10), 0, 0, 0);
        TextView nome = texto(this, "", 22, FG, display);
        nome.setText(android.text.Html.fromHtml("Ponte<font color='#ff2e45'>Gamer</font>", 0));
        t.addView(nome);
        t.addView(texto(this, "Seu streaming pelo 4G, sem mexer nele", 12, MUTED, body));
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        View sep = new View(this);
        sep.setBackgroundColor(LINE);
        LinearLayout c = coluna(this);
        c.addView(l);
        c.addView(sep, new LinearLayout.LayoutParams(-1, 1));
        return c;
    }

    private void montar() {
        conteudo.removeAllViews();
        faseBadge = null;
        if (!dados.pareado()) montarPareamento();
        else montarPonte();
        atualizar();
    }

    private void montarPareamento() {
        LinearLayout c = cartao(this);
        c.addView(rotulo(this, "Primeira vez"));
        c.addView(titulo(this, "Parear com o PC"));
        c.addView(nota(this, "1. No PC, abra a Ponte Gamer e clique em \"Mostrar QR de pareamento\".\n"
                + "2. Com o celular no mesmo Wi-Fi do PC, leia o QR aqui.\n"
                + "Depois disso a ponte funciona de qualquer lugar, pelo 4G."));
        LinearLayout ler = acaoGrande(this, "Ler QR do PC", "Usa o leitor do Google, sem pedir câmera", BLUE, true);
        ler.setOnClickListener(v -> lerQr());
        c.addView(ler);
        LinearLayout dig = acaoGrande(this, "Digitar código", "IP do PC + código de 8 letras do painel", LINE, false);
        c.addView(dig);
        LinearLayout form = coluna(this);
        form.setVisibility(View.GONE);
        EditText ip = campo(this, "IP do PC (ex.: 192.168.0.10)", true);
        EditText cod = campo(this, "Código (ex.: ABCD-2345)", false);
        Button ok = botao(this, "Parear", 1);
        form.addView(ip);
        form.addView(cod);
        form.addView(ok);
        c.addView(form);
        dig.setOnClickListener(v -> form.setVisibility(form.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        ok.setOnClickListener(v -> parearCom(() -> Pareamento.doCodigo(ip.getText().toString(), cod.getText().toString())));
        conteudo.addView(c);

        LinearLayout info = cartao(this);
        info.addView(rotulo(this, "Como funciona"));
        info.addView(nota(this, "A Ponte Gamer cria um túnel WireGuard só até o seu PC. No 4G, o celular alcança o mesmo "
                + "IP local que você já digita no app de streaming, com o mesmo PIN. O resto da internet do celular "
                + "não passa pelo túnel. Nada é instalado ou mudado no seu app de streaming."));
        conteudo.addView(info);
    }

    private void montarPonte() {
        // Ponte: ligar/desligar
        LinearLayout c = cartao(this);
        c.addView(brilho(c));
        c.addView(rotulo(this, "Ponte até " + dados.pcNome()));
        LinearLayout lb = linha(this);
        lb.setPadding(0, dp(8), 0, 0);
        faseBadge = badge(this, "Desligada", MUTED);
        lb.addView(faseBadge);
        c.addView(lb);
        faseDetalhe = nota(this, "");
        c.addView(faseDetalhe);
        btnLigar = acaoGrande(this, "Ativar ponte", "Use no 4G ou fora de casa", BLUE, true);
        btnLigarTitulo = (TextView) btnLigar.getChildAt(0);
        btnLigarSub = (TextView) btnLigar.getChildAt(1);
        btnLigar.setOnClickListener(v -> alternar());
        c.addView(btnLigar);
        conteudo.addView(c);

        // IP para digitar
        LinearLayout ipc = cartao(this);
        ipc.addView(rotulo(this, "IP para digitar no app de streaming"));
        ipGrande = texto(this, dados.lanIp(), 36, FG, mono);
        ipGrande.setPadding(0, dp(6), 0, 0);
        ipc.addView(ipGrande);
        ipNota = nota(this, "");
        ipc.addView(ipNota);
        btnCopiar = botao(this, "Copiar IP", 1);
        btnCopiar.setOnClickListener(v -> copiarIp());
        ipc.addView(btnCopiar);
        btnAbrirStreaming = botao(this, "Abrir o app de streaming", 0);
        btnAbrirStreaming.setOnClickListener(v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(PACOTE_STREAMING);
            if (i != null) startActivity(i);
        });
        ipc.addView(btnAbrirStreaming);
        conteudo.addView(ipc);

        // Qualidade
        LinearLayout q = cartao(this);
        q.addView(rotulo(this, "Qualidade da conexão"));
        vAcessivel = par(this, q, "PC acessível")[1];
        vConexao = par(this, q, "Conexão")[1];
        vVia = par(this, q, "Pelo endereço")[1];
        vLatencia = par(this, q, "Latência (linha parada)")[1];
        vLatCarga = par(this, q, "Latência com vídeo chegando")[1];
        vPerda = par(this, q, "Perda de pacotes (10 s)")[1];
        vTransmissor = par(this, q, "Transmissor no PC")[1];
        vRede = par(this, q, "Rede do celular")[1];
        vHandshake = par(this, q, "Último handshake")[1];
        q.addView(nota(this, "Latência e perda medidas pela ponte (4 pacotes pequenos por segundo, ida e volta até o PC). "
                + "O app de streaming mostra as dele no HUD."));
        conteudo.addView(q);

        // Testes
        LinearLayout t = cartao(this);
        t.addView(rotulo(this, "Testes da ponte"));
        t.addView(titulo(this, "TCP, UDP e vídeo simulado"));
        t.addView(nota(this, "Imita o seu streaming em portas próprias: TCP no IP local do PC, porta de vídeo negociada, "
                + "controle por UDP e uma rajada de vídeo enquanto mede a resposta do controle."));
        t.addView(segmentado());
        Button bt = botao(this, "Testar a ponte", 1);
        resultadoTeste = texto(this, "", 12.5f, FG, mono);
        resultadoTeste.setPadding(0, dp(10), 0, 0);
        bt.setOnClickListener(v -> testar());
        t.addView(bt);
        t.addView(resultadoTeste);
        Button bm = botao(this, "Teste de MTU (pacotes grandes)", 0);
        resultadoMtu = texto(this, "", 12.5f, FG, mono);
        resultadoMtu.setPadding(0, dp(10), 0, 0);
        bm.setOnClickListener(v -> testarMtu());
        t.addView(bm);
        t.addView(resultadoMtu);
        conteudo.addView(t);

        // Pareamento
        LinearLayout p = cartao(this);
        p.addView(rotulo(this, "Pareamento"));
        par(this, p, "PC")[1].setText(dados.pcNome());
        par(this, p, "IP do celular no túnel")[1].setText(dados.tunCel());
        par(this, p, "MTU do túnel")[1].setText(String.valueOf(dados.mtu()));
        Button repar = botao(this, "Parear de novo", 0);
        repar.setOnClickListener(v -> lerQr());
        p.addView(repar);
        Button esq = botao(this, "Esquecer este PC", 2);
        esq.setOnClickListener(v -> {
            if (!"armado".equals(esq.getTag())) {
                esq.setTag("armado");
                esq.setText("Toque de novo para esquecer");
                esq.setBackground(caixa(BAD, BAD, 1, 12));
                esq.setTextColor(ON_ACCENT);
                h.postDelayed(() -> { esq.setTag(null); esq.setText("Esquecer este PC"); esq.setBackground(caixa(Color.TRANSPARENT, BAD, 1, 12)); esq.setTextColor(BAD); }, 3000);
                return;
            }
            desligarPonte();
            dados.esquecer();
            montar();
        });
        p.addView(esq);
        conteudo.addView(p);

        // Dicas
        LinearLayout d = cartao(this);
        d.addView(rotulo(this, "Dicas"));
        d.addView(nota(this, "• Em casa, no Wi-Fi, desative a ponte e use o streaming como sempre.\n"
                + "• \"PC inacessível\": a Ponte Gamer precisa estar aberta no PC e a porta UDP do túnel aberta no "
                + "roteador (ou IPv6). Se a internet de casa for CGNAT, só IPv6 ou um retransmissor resolvem.\n"
                + "• Conexão direta: o vídeo vai do PC para o celular sem passar por servidor nenhum (sem mensalidade). "
                + "Retransmitida: todo o vídeo passa pelo servidor do retransmissor e consome o tráfego dele.\n"
                + "• Os dados móveis contam o tráfego do vídeo normalmente (≈ 5,4 GB por hora a 12 Mbit/s)."));
        conteudo.addView(d);
    }

    private View brilho(LinearLayout c) {
        // círculo azul suave vazando no canto (decorativo); fica atrás por ser o primeiro filho com altura 0
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 0));
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(dp(120));
        g.setColors(new int[]{BLUE_SOFT, 0x003AA8FF});
        g.setGradientCenter(1f, 1f);
        GradientDrawable base = caixa(SURFACE, LINE, 1, 14);
        c.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base, g}) {{
            setLayerInset(1, dp(1), dp(1), dp(1), dp(1));
        }});
        return v;
    }

    private View segmentado() {
        LinearLayout trilho = linha(this);
        trilho.setBackground(caixa(SURFACE2, LINE, 1, 12));
        trilho.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        trilho.setLayoutParams(lp);
        int[] opcoes = {5, 12, 25};
        TextView[] vs = new TextView[3];
        for (int i = 0; i < 3; i++) {
            int mbps = opcoes[i];
            TextView o = texto(this, mbps + " Mbit/s", 14, MUTED, bodyBold);
            o.setGravity(Gravity.CENTER);
            o.setMinHeight(dp(38));
            vs[i] = o;
            o.setOnClickListener(v -> { dados.mbpsTeste(mbps); pintarSegmentado(vs, opcoes); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) p.leftMargin = dp(4);
            trilho.addView(o, p);
        }
        pintarSegmentado(vs, opcoes);
        return trilho;
    }

    private void pintarSegmentado(TextView[] vs, int[] opcoes) {
        for (int i = 0; i < vs.length; i++) {
            boolean on = opcoes[i] == dados.mbpsTeste();
            vs[i].setBackground(on ? caixa(BLUE, 0, 0, 9) : null);
            vs[i].setTextColor(on ? ON_ACCENT : MUTED);
        }
    }

    // ------------------------------------------------------------------ estado ao vivo

    private void atualizar() {
        if (faseBadge == null) return;
        PonteService.Estado e = PonteService.estado;
        Sonda s = e.sonda;
        String fase = e.ligada ? e.fase : "desligada";
        boolean conectada = "conectada".equals(fase);
        int cor;
        String nome;
        switch (fase) {
            case "conectada": cor = OK; nome = e.relay ? "Conectada · retransmitida" : "Conectada · direta"; break;
            case "conectando": cor = BLUE; nome = "Conectando…"; break;
            case "inacessivel": cor = BAD; nome = "PC inacessível"; break;
            default: cor = MUTED; nome = "Desligada";
        }
        faseBadge.setText("● " + nome);
        faseBadge.setTextColor(cor);
        faseBadge.setBackground(caixa((cor & 0x00FFFFFF) | 0x24000000, cor, 1, 999));
        faseDetalhe.setText(e.ligada ? e.detalhe : "Toque em Ativar quando estiver fora de casa (no 4G ou em outro Wi-Fi).");
        faseDetalhe.setVisibility(TextUtils.isEmpty(faseDetalhe.getText()) ? View.GONE : View.VISIBLE);
        btnLigarTitulo.setText(e.ligada ? "Desativar ponte" : "Ativar ponte");
        btnLigarSub.setText(e.ligada ? "Volta tudo ao normal no celular" : "Use no 4G ou fora de casa");

        ipGrande.setText(dados.lanIp());
        ipGrande.setTextColor(conectada ? FG : MUTED);
        ipNota.setText(conectada
                ? "PC acessível. Abra o app de streaming, digite este IP e o PIN de sempre."
                : e.ligada ? "Aguarde o PC ficar acessível." : "No Wi-Fi de casa, use este IP direto, sem a ponte.");
        btnCopiar.setEnabled(true);
        btnAbrirStreaming.setVisibility(getPackageManager().getLaunchIntentForPackage(PACOTE_STREAMING) != null ? View.VISIBLE : View.GONE);

        boolean resp = s != null && s.respondendo();
        vAcessivel.setText(resp ? "sim" : e.ligada ? "não" : "—");
        vAcessivel.setTextColor(resp ? OK : e.ligada ? BAD : MUTED);
        vConexao.setText(!conectada ? "—" : e.relay ? "retransmitida" : "direta");
        vConexao.setTextColor(conectada && e.relay ? WARN : FG);
        vVia.setText(e.ligada && !e.endpointTipo.isEmpty() ? PonteService.nomeTipo(e.endpointTipo) : "—");
        double[] r = s == null ? null : s.rtt(false);
        double[] rc = s == null ? null : s.rtt(true);
        vLatencia.setText(r == null ? "—" : String.format(Locale.ROOT, "%.0f ms · p95 %.0f", r[0], r[1]));
        vLatCarga.setText(rc == null ? "sem vídeo ainda" : String.format(Locale.ROOT, "%.0f ms · p95 %.0f", rc[0], rc[1]));
        if (r != null && rc != null) vLatCarga.setTextColor(rc[0] - r[0] > 30 ? WARN : OK);
        else vLatCarga.setTextColor(MUTED);
        double perda = s == null ? -1 : s.perda();
        vPerda.setText(perda < 0 ? "—" : String.format(Locale.ROOT, "%.1f%%", perda));
        vPerda.setTextColor(perda < 0 ? MUTED : perda > 2 ? WARN : OK);
        JSONObject pc = s == null ? null : s.estadoPc;
        if (pc != null) {
            boolean aberto = pc.optBoolean("transmissorAberto");
            vTransmissor.setText(aberto ? "aberto (porta " + pc.optInt("transmissorPorta") + ")" : "fechado");
            vTransmissor.setTextColor(aberto ? OK : WARN);
        } else { vTransmissor.setText("—"); vTransmissor.setTextColor(MUTED); }
        vRede.setText(e.rede.isEmpty() ? "—" : e.rede);
        long hs = e.handshakeMs;
        vHandshake.setText(!e.ligada || hs <= 0 ? "—" : ((System.currentTimeMillis() - hs) / 1000) + " s atrás");
    }

    // ------------------------------------------------------------------ ações

    private void alternar() {
        if (PonteService.estado.ligada) { desligarPonte(); return; }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        Intent pedir = VpnService.prepare(this);
        if (pedir != null) startActivityForResult(pedir, PEDIDO_VPN);
        else ligarPonte();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PEDIDO_VPN) {
            if (res == RESULT_OK) ligarPonte();
            else toast("Sem a permissão de VPN do Android a ponte não consegue criar a rota até o PC.");
        }
    }

    private void ligarPonte() {
        PonteService.estado.ligada = true;
        PonteService.estado.fase = "conectando";
        startForegroundService(new Intent(this, PonteService.class).setAction(PonteService.LIGAR));
        atualizar();
    }

    private void desligarPonte() {
        if (!PonteService.estado.ligada) return;
        startService(new Intent(this, PonteService.class).setAction(PonteService.DESLIGAR));
        PonteService.estado.ligada = false;
        atualizar();
    }

    private void copiarIp() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("IP do PC", dados.lanIp()));
        toast("IP " + dados.lanIp() + " copiado");
    }

    private void lerQr() {
        GmsBarcodeScannerOptions op = new GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build();
        GmsBarcodeScanning.getClient(this, op).startScan()
                .addOnSuccessListener(bc -> {
                    String v = bc.getRawValue();
                    if (v != null) parearCom(() -> Pareamento.doQr(v));
                })
                .addOnFailureListener(e -> toast("Leitor de QR indisponível. Use \"Digitar código\"."));
    }

    interface Fonte { Pareamento.Pedido criar() throws Exception; }

    private void parearCom(Fonte f) {
        Pareamento.Pedido p;
        try { p = f.criar(); } catch (Exception e) { toast(e.getMessage()); return; }
        toast("Pareando com " + p.host + "…");
        new Thread(() -> {
            try {
                JSONObject d = Pareamento.parear(p, dados.chavePublica());
                boolean estavaLigada = PonteService.estado.ligada;
                runOnUiThread(() -> {
                    if (estavaLigada) desligarPonte();
                    dados.salvarPareamento(d);
                    montar();
                    toast("Pareado com " + dados.pcNome() + "!");
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast(e.getMessage()));
            }
        }).start();
    }

    private void testar() {
        if (testando) return;
        testando = true;
        resultadoTeste.setText("Começando…");
        String lan = dados.lanIp(), cel = dados.tunCel();
        int porta = dados.portaTeste(), mbps = dados.mbpsTeste();
        new Thread(() -> {
            String r = TestePonte.rodar(lan, porta, cel, mbps, s -> runOnUiThread(() -> resultadoTeste.setText(s)));
            runOnUiThread(() -> { resultadoTeste.setText(r); testando = false; });
        }).start();
    }

    private void testarMtu() {
        resultadoMtu.setText("Testando…");
        String pc = dados.tunPc();
        int porta = dados.portaSonda(), mtu = dados.mtu();
        new Thread(() -> {
            String r;
            try { r = Sonda.testeMtu(InetAddress.getByName(pc), porta, mtu); } catch (Exception e) { r = e.getMessage(); }
            String fr = r;
            runOnUiThread(() -> resultadoMtu.setText(fr));
        }).start();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ------------------------------------------------------------------ Robin Bug — Canais

    private View marca() {
        LinearLayout c = coluna(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(22);
        c.setLayoutParams(lp);
        View sep = new View(this);
        sep.setBackgroundColor(LINE);
        c.addView(sep, new LinearLayout.LayoutParams(-1, 1));

        FrameLayout banner = new FrameLayout(this) {
            @Override protected void onMeasure(int w, int hh) {
                int largura = MeasureSpec.getSize(w);
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(largura * 9 / 16, MeasureSpec.EXACTLY));
            }
        };
        banner.setBackground(caixa(0xFF05070C, LINE, 1, 16));
        banner.setClipToOutline(true);
        ImageView img = new ImageView(this);
        img.setImageResource(R.drawable.robin_bug);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setContentDescription("Robin Bug, personagem de capuz com rosto de LED sorrindo, segurando uma lupa diante do computador");
        banner.addView(img, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout cap = coluna(this);
        GradientDrawable deg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x0003050A, 0xEB03050A});
        cap.setBackground(deg);
        cap.setPadding(dp(14), dp(40), dp(14), dp(12));
        TextView t1 = texto(this, "", 20, 0xFFF2F5FB, display);
        t1.setText(android.text.Html.fromHtml("Robin <font color='#ff4558'>Bug</font> — @eusourobinbug! 🎭🏹", 0));
        cap.addView(t1);
        cap.addView(texto(this, "Criado por Robin Bug", 13, 0xFF9FB6D6, body));
        banner.addView(cap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = dp(20);
        c.addView(banner, bl);

        String u = "eusourobinbug";
        String[][] redes = {
                {"YouTube", "YT", "#ff0033", "https://www.youtube.com/@" + u},
                {"Instagram", "IG", "#d62976", "https://www.instagram.com/" + u},
                {"TikTok", "TT", "#111111", "https://www.tiktok.com/@" + u},
                {"Facebook", "FB", "#1877f2", "https://www.facebook.com/profile.php?id=61597163637330"},
                {"Kwai", "KW", "#ff7a00", "https://www.kwai.com/@" + u},
                {"X", "X", "#000000", "https://x.com/" + u}};
        String[][] foruns = {
                {"Reddit", "RD", "#ff4500", "https://www.reddit.com/user/" + u},
                {"GitHub", "GH", "#24292f", "https://github.com/" + u},
                {"TabNews", "TN", "#0e7a4a", "https://www.tabnews.com.br/" + u}};
        TextView r1 = rotulo(this, "Redes");
        r1.setPadding(0, dp(12), 0, 0);
        c.addView(r1);
        c.addView(grade(redes));
        TextView r2 = rotulo(this, "Fóruns e comunidades");
        r2.setPadding(0, dp(12), 0, 0);
        c.addView(r2);
        c.addView(grade(foruns));
        TextView sig = texto(this, "PONTE GAMER · por Robin Bug — @eusourobinbug", 12, MUTED, body);
        sig.setGravity(Gravity.CENTER);
        sig.setPadding(0, dp(14), 0, dp(8));
        c.addView(sig, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private View grade(String[][] itens) {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        g.setPadding(0, dp(6), 0, 0);
        for (String[] it : itens) {
            LinearLayout b = linha(this);
            b.setBackground(caixa(SURFACE, LINE, 1, 12));
            b.setPadding(dp(8), 0, dp(8), 0);
            b.setMinimumHeight(dp(44));
            TextView ic = texto(this, it[1], 9, Color.WHITE, mono);
            ic.setGravity(Gravity.CENTER);
            ic.setBackground(caixa(Color.parseColor(it[2]), 0, 0, 7));
            b.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
            TextView nm = texto(this, it[0], 12, FG, bodyBold);
            nm.setPadding(dp(6), 0, 0, 0);
            nm.setSingleLine(true);
            nm.setEllipsize(TextUtils.TruncateAt.END);
            b.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
            b.setContentDescription(it[0] + " @eusourobinbug");
            b.setOnClickListener(v -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(it[3]))); } catch (Exception ignored) { }
            });
            apertar(b);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            g.addView(b, lp);
        }
        return g;
    }

    /** Logo do Estilo Bug: quadrado arredondado vermelho, olhos azuis "– –" e sorriso vermelho. */
    static final class Logo extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Logo(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float s = getWidth() / 34f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(2 * s);
            p.setColor(RED);
            c.drawRoundRect(new RectF(s, s, 33 * s, 33 * s), 9 * s, 9 * s, p);
            p.setStrokeWidth(2.6f * s);
            p.setColor(BLUE);
            c.drawLine(10 * s, 14 * s, 13 * s, 14 * s, p);
            c.drawLine(21 * s, 14 * s, 24 * s, 14 * s, p);
            p.setColor(RED);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(10 * s, 20 * s);
            path.cubicTo(13 * s, 24 * s, 21 * s, 24 * s, 24 * s, 20 * s);
            c.drawPath(path, p);
        }
    }
}
