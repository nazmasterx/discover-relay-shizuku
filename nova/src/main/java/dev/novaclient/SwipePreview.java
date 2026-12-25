package dev.novaclient;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * A noninteractive loading surface, drawn once at layout size. Just the parent
 * translation changes during the drag. No screenshots, WebView or image fetch.
 */
final class SwipePreview extends View {
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path clip = new Path(), layer = new Path();
    private final float density;
    private final boolean dark;
    private final int stroke, muted, edge;
    private Drawable icon;

    SwipePreview(Context context, boolean dark) {
        super(context);
        this.dark = dark;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        density = getResources().getDisplayMetrics().density;
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        title.setTextSize(Math.min(27*density,19*getResources().getDisplayMetrics().scaledDensity));
        title.setColor(dark ? 0xffe3e3e3 : 0xff303134);
        stroke = dark ? 0xff343538 : 0xffe5e8ec;
        muted = dark ? 0xff2a2b2e : 0xffeff1f4;
        edge = dark ? 0xff2d2e30 : 0xffedeff2;
        // Standard Android app icon only. No simulated text input or buttons.
        try {
            icon = context.getPackageManager().getApplicationIcon(Provider.GOOGLE);
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
    }

    static int paper(boolean night) { return night ? 0xff131314 : 0xffffffff; }

    private void bar(Canvas c, float x, float y, float width, float height, int colour) {
        brush.setColor(colour);
        c.drawRoundRect(x,y,x+width,y+height,height/2,height/2,brush);
    }

    private void scene(Canvas c, float x, float y, float w, float h, int index) {
        c.save();
        c.translate(x,y);
        box.set(0,0,w,h);
        clip.rewind();
        clip.addRoundRect(box,18*density,18*density,Path.Direction.CW);
        c.clipPath(clip);
        boolean blue = (index&1)==0;
        c.drawColor(dark ? (blue ? 0xff212a33 : 0xff252733)
                         : (blue ? 0xffeaf1fa : 0xfff1eff9));
        brush.setColor(dark ? (blue ? 0xff46586b : 0xff524965)
                            : (blue ? 0xffcfdef2 : 0xffe1d9f5));
        if (!blue) { c.translate(w,0); c.scale(-1,1); }
        c.drawCircle(.69f*w, .35f*h, .13f*h, brush);
        brush.setColor(dark ? (blue ? 0xff2a3847 : 0xff343144)
                            : (blue ? 0xffdce8f6 : 0xffe8e4f4));
        layer.rewind(); layer.moveTo(0,.72f*h);
        layer.cubicTo(.23f*w,.86f*h,.27f*w,.34f*h,.51f*w,.51f*h);
        layer.cubicTo(.66f*w,.62f*h,.73f*w,.89f*h,w,.52f*h);
        layer.lineTo(w,h); layer.lineTo(0,h); layer.close();
        c.drawPath(layer,brush);
        brush.setColor(dark ? (blue ? 0xff344558 : 0xff413d54)
                            : (blue ? 0xffccddf1 : 0xffddd7ed));
        layer.rewind();layer.moveTo(0,.6f*h);
        layer.cubicTo(.28f*w,.37f*h,.32f*w,.96f*h,.62f*w,.77f*h);
        layer.cubicTo(.8f*w,.67f*h,.9f*w,.5f*h,w,.62f*h);
        layer.lineTo(w,h); layer.lineTo(0,h); layer.close();
        c.drawPath(layer,brush);
        c.restore();
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float d=density;
        float w=Math.min(getWidth()-32*d,560*d);
        if (w<80*d) return;
        float x=(getWidth()-w)/2, y=36*d;
        float emblem=icon==null ? 0 : 38*d;
        float head=(getWidth()-title.measureText("Discover")-emblem)/2;
        if (icon!=null) {
            icon.setBounds(Math.round(head),Math.round(y-15*d),Math.round(head+30*d),Math.round(y+15*d));
            icon.draw(c);
        }
        c.drawText("Discover",head+emblem,y-(title.ascent()+title.descent())*.5f,title);
        float h=Math.min(w*.545f,236*d);
        y=74*d;
        for(int i=0; y<getHeight() && i<8; i++) {
            scene(c,x,y,w,h,i);
            y+=h+16*d;
            bar(c,x,y,w*(i%2==0?.94f:.83f),15*d,stroke);
            bar(c,x,y+24*d,w*(i%2==0?.62f:.72f),15*d,stroke);
            brush.setColor(muted);
            c.drawCircle(x+9*d,y+66*d,9*d,brush);
            bar(c,x+27*d,y+61*d,w*.28f,10*d,muted);
            y+=94*d;
            brush.setColor(edge);
            c.drawRect(x,y,x+w,y+Math.max(1,d*.55f),brush);
            y+=20*d;
        }
    }
}
