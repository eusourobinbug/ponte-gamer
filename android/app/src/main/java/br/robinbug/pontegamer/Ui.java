package br.robinbug.pontegamer;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Peças do Estilo Bug para Android (cores, fontes, cartões, botões, badges). */
final class Ui {
    static final int BG = 0xFF07090F, SURFACE = 0xFF0E131E, SURFACE2 = 0xFF151B29, LINE = 0xFF222B3E;
    static final int FG = 0xFFEAF0FA, MUTED = 0xFF8D97AD;
    static final int RED = 0xFFFF2E45, BLUE = 0xFF3AA8FF, OK = 0xFF2FD27A, WARN = 0xFFFFB020, BAD = 0xFFFF5A6A;
    static final int ON_ACCENT = 0xFF05070C;
    static final int RED_SOFT = 0x24FF2E45, BLUE_SOFT = 0x243AA8FF;

    static Typeface display, body, bodyBold, mono;
    private static float d;

    static void iniciar(Context c) {
        d = c.getResources().getDisplayMetrics().density;
        if (display != null) return;
        display = Typeface.createFromAsset(c.getAssets(), "fonts/ChakraPetch-SemiBold.ttf");
        body = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-Regular.ttf");
        bodyBold = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-SemiBold.ttf");
        mono = Typeface.createFromAsset(c.getAssets(), "fonts/JetBrainsMono-Medium.ttf");
    }

    static int dp(float v) { return Math.round(v * d); }

    static GradientDrawable caixa(int fundo, int borda, float bordaDp, float raioDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fundo);
        g.setCornerRadius(dp(raioDp));
        if (borda != 0) g.setStroke(Math.max(1, dp(bordaDp)), borda);
        return g;
    }

    static LinearLayout coluna(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout linha(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout cartao(Context c) {
        LinearLayout l = coluna(c);
        l.setBackground(caixa(SURFACE, LINE, 1, 14));
        l.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        l.setLayoutParams(lp);
        return l;
    }

    static TextView texto(Context c, String s, float sp, int cor, Typeface tf) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(cor);
        t.setTypeface(tf);
        t.setLineSpacing(0, 1.12f);
        return t;
    }

    static TextView rotulo(Context c, String s) {
        TextView t = texto(c, s.toUpperCase(java.util.Locale.ROOT), 11, MUTED, bodyBold);
        t.setLetterSpacing(0.09f);
        return t;
    }

    static TextView titulo(Context c, String s) {
        TextView t = texto(c, s, 20, FG, display);
        t.setPadding(0, dp(2), 0, dp(6));
        return t;
    }

    static TextView nota(Context c, String s) {
        TextView t = texto(c, s, 13.5f, MUTED, body);
        t.setPadding(0, dp(6), 0, 0);
        return t;
    }

    static Button botao(Context c, String s, int estilo) { // 0 normal, 1 primário, 2 perigo
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTypeface(bodyBold);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setMinHeight(dp(46));
        b.setMinimumHeight(dp(46));
        b.setStateListAnimator(null);
        int fundo = estilo == 1 ? BLUE : estilo == 2 ? Color.TRANSPARENT : SURFACE2;
        int borda = estilo == 1 ? BLUE : estilo == 2 ? BAD : LINE;
        b.setTextColor(estilo == 1 ? ON_ACCENT : estilo == 2 ? BAD : FG);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), caixa(fundo, borda, 1, 12), null));
        apertar(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    /** Toque: encolhe para 97% (o "active" do Estilo Bug). */
    static void apertar(View v) {
        v.setOnTouchListener((vv, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) vv.animate().scaleX(.97f).scaleY(.97f).setDuration(60).start();
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                vv.animate().scaleX(1f).scaleY(1f).setDuration(80).start();
            return false;
        });
    }

    /** Botão grande de ação: borda colorida, título em Chakra Petch, glow azul quando é o próximo passo. */
    static LinearLayout acaoGrande(Context c, String titulo, String sub, int cor, boolean brilho) {
        LinearLayout l = coluna(c);
        GradientDrawable g = caixa(SURFACE, cor, 1.5f, 16);
        l.setBackground(brilho ? new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                caixa(cor == BLUE ? BLUE_SOFT : RED_SOFT, 0, 0, 19), g}) {{ setLayerInset(1, dp(3), dp(3), dp(3), dp(3)); }} : g);
        l.setPadding(dp(brilho ? 19 : 16), dp(brilho ? 17 : 14), dp(16), dp(brilho ? 17 : 14));
        TextView t = texto(c, titulo, 19, FG, display);
        TextView s = texto(c, sub, 13, MUTED, body);
        l.addView(t);
        l.addView(s);
        l.setClickable(true);
        l.setFocusable(true);
        apertar(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        l.setLayoutParams(lp);
        return l;
    }

    static TextView badge(Context c, String s, int cor) {
        TextView t = texto(c, "● " + s, 12, cor, bodyBold);
        t.setBackground(caixa((cor & 0x00FFFFFF) | 0x24000000, cor, 1, 999));
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        return t;
    }

    /** Linha "rótulo ........ valor" dentro do cartão (fundo surface2). */
    static TextView[] par(Context c, LinearLayout pai, String rotulo) {
        LinearLayout l = linha(c);
        l.setBackground(caixa(SURFACE2, 0, 0, 10));
        l.setPadding(dp(10), dp(9), dp(10), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        l.setLayoutParams(lp);
        TextView k = texto(c, rotulo, 13, FG, bodyBold);
        TextView v = texto(c, "—", 13.5f, FG, mono);
        v.setGravity(Gravity.END);
        l.addView(k, new LinearLayout.LayoutParams(0, -2, 1));
        l.addView(v, new LinearLayout.LayoutParams(-2, -2));
        pai.addView(l);
        return new TextView[]{k, v};
    }

    static EditText campo(Context c, String dica, boolean numerico) {
        EditText e = new EditText(c);
        e.setHint(dica);
        e.setHintTextColor(MUTED);
        e.setTextColor(FG);
        e.setTypeface(mono);
        e.setSingleLine(true);
        e.setBackground(caixa(SURFACE2, LINE, 1, 12));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setInputType(numerico ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        e.setLayoutParams(lp);
        return e;
    }
}
