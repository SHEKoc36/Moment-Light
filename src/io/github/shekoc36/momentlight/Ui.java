package io.github.shekoc36.momentlight;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.TextView;

final class Ui {
    static boolean dark(Context c) { return ThemePrefs.dark(c); }
    static int bg(Context c) { return dark(c) ? 0xff2a2c26 : 0xfffffefa; }
    static int card(Context c) { return dark(c) ? 0xff2c3227 : 0xfffffefa; }
    static int ink(Context c) { return dark(c) ? 0xffecece2 : 0xff242421; }
    static int muted(Context c) { return dark(c) ? 0xff96998d : 0xff8a8980; }
    static int line(Context c) { return dark(c) ? 0xff494d41 : 0xffdcdcd4; }
    static int accent() { return 0xffffdc55; }
    static int dp(Context c, float n) { return (int)(n*c.getResources().getDisplayMetrics().density+.5f); }
    static GradientDrawable shape(int color, int radius, int stroke) { GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(radius); if(stroke!=0)d.setStroke(2,stroke); return d; }
    static GradientDrawable pill(Context c,int color) { GradientDrawable d=shape(color,dp(c,40),0);d.setStroke(Math.max(1,dp(c,1)),color==accent()?0xff242421:ink(c));return d; }
    static GradientDrawable softCard(Context c) { GradientDrawable d=shape(card(c),0,0);float r=dp(c,24),s=dp(c,5);d.setCornerRadii(new float[]{r,r,r,r,r,r,s,s});d.setStroke(Math.max(1,dp(c,1)),dark(c)?0xff525a46:0xffdeded4);return d; }
    static Drawable paper(Context c,boolean featured) { return new PaperDrawable(c,featured); }
    static TextView text(Context c, String s, int size, boolean bold) { TextView t=new TextView(c); t.setText(s); t.setTextSize(size); t.setTextColor(ink(c)); t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));t.setIncludeFontPadding(false);t.setLineSpacing(dp(c,2),1f); return t; }
    static TextView button(Context c,String s) { TextView t=text(c,s,14,false); t.setGravity(Gravity.CENTER);t.setMinHeight(dp(c,48)); t.setPadding(dp(c,16),dp(c,10),dp(c,16),dp(c,10));t.setBackground(new RippleDrawable(ColorStateList.valueOf(dark(c)?0x18ffffff:0x0c242421),pill(c,bg(c)),null)); return t; }
    static TextView primary(Context c,String s) { TextView t=button(c,s);t.setTextColor(0xff242421);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x14242421),pill(c,accent()),null));return t; }
}
