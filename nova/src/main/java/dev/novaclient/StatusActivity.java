package dev.novaclient;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

/** Local settings, with an inline rehearsal of the same swipe path used in Nova. */
public final class StatusActivity extends Activity implements Panel.Listener {
    private int bg, card, ink, body, mint, active, buttonInk;
    private final LinearLayout[] cards = new LinearLayout[3];
    private final TextView[] marks = new TextView[3];
    private TextView setup, stats, permissionLabel, extra;
    private LinearLayout more, timing;
    private final Button[] choices = new Button[3];
    private TextView timingDetail;
    private Button permission, test;
    private Panel demo;
    private boolean expanded;

    private int d(int dp) { return Math.round(getResources().getDisplayMetrics().density * dp); }
    private GradientDrawable tile(int fill, int edge) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(d(20));
        if (edge != 0) shape.setStroke(d(1), edge);
        return shape;
    }
    private LinearLayout box(int direction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(direction);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    private TextView line(LinearLayout parent,String copy,int size,int color,boolean bold) {
        TextView v = new TextView(this);
        v.setText(copy);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(0,1.08f);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        v.setPadding(0,d(3),0,d(3));
        parent.addView(v);
        return v;
    }
    private void block(LinearLayout parent, View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin = d(top);
        parent.addView(v,lp);
    }
    private Button action(String title,Runnable event) {
        Button b = new Button(this,null,0);
        b.setText(title);
        b.setGravity(Gravity.CENTER);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setMinimumHeight(d(56));
        b.setPadding(d(12),d(12),d(12),d(12));
        b.setTextColor(buttonInk);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x32192921),tile(mint,0),null));
        b.setOnClickListener(v -> event.run());
        return b;
    }
    private void showTiming(int speed) {
        for (int i=0; i<choices.length; i++) {
            Button v=choices[i];
            boolean selected=speed==i;
            v.setSelected(selected);
            v.setTextColor(selected ? buttonInk : ink);
            v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30298c79),
                tile(selected ? mint : bg,0),null));
        }
        timingDetail.setText(speed == 0 ? "A short fade when Google opens quickly."
            : speed == 2 ? "The preview stays a little longer while Google opens."
            : "If you see a flash after release, try Longer.");
    }

    private void addTiming(LinearLayout page) {
        timing=box(LinearLayout.VERTICAL);
        timing.setPadding(d(16),d(12),d(16),d(13));
        timing.setBackground(tile(card,0));
        block(page,timing,12);
        line(timing,"After release",16,ink,true);
        LinearLayout strip=box(LinearLayout.HORIZONTAL);
        block(timing,strip,9);
        String[] names={"Quick","Standard","Longer"};
        for (int i=0;i<choices.length;i++) {
            final int pos=i;
            Button b=choices[i]=action(names[i],() -> {
                Provider.setTiming(this,pos);
                showTiming(pos);
            });
            b.setTextSize(14);
            b.setMinHeight(d(48));
            b.setMinimumHeight(d(48));
            b.setPadding(d(3),d(7),d(3),d(7));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
            if(i!=0) lp.setMarginStart(d(6));
            strip.addView(b,lp);
        }
        timingDetail=line(timing,"",13,body,false);
        timingDetail.setPadding(0,d(9),0,d(1));
        timingDetail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        showTiming(Provider.timing(this));
    }

    private void select(int choice) {
        for (int i=0;i<3;i++) {
            boolean selected = i == choice;
            cards[i].setSelected(selected);
            cards[i].setBackground(tile(selected ? active : card, selected ? mint : 0));
            marks[i].setText(selected ? "●" : "○");
            marks[i].setTextColor(selected ? mint : body);
        }
        more.setVisibility(expanded ? View.VISIBLE : View.GONE);
        extra.setText(expanded ? "Hide web options   −" : "Other feed options   ＋");
        timing.setVisibility(choice==Provider.APP ? View.VISIBLE : View.GONE);
        test.setText(choice == Provider.APP ? "Swipe here to try   →" : "Preview panel");
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        boolean night = (getResources().getConfiguration().uiMode &
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        bg = night ? 0xff091b25 : 0xfff0f5f7;
        card = night ? 0xff132d3b : 0xffffffff;
        ink = night ? 0xffeffbff : 0xff102c39;
        body = night ? 0xffb3cbd3 : 0xff485e69;
        mint = night ? 0xff85e9c8 : 0xff006b56;
        active = night ? 0xff123634 : 0xffe2f5ee;
        buttonInk = night ? 0xff073429 : 0xffffffff;
        getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setOnApplyWindowInsetsListener((v,insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(d(20)+bars.left, d(22)+bars.top, d(20)+bars.right, d(26)+bars.bottom);
            return insets;
        });
        LinearLayout page = box(LinearLayout.VERTICAL);
        LinearLayout title = box(LinearLayout.HORIZONTAL);
        LinearLayout intro = box(LinearLayout.VERTICAL);
        title.addView(intro,new LinearLayout.LayoutParams(0,-2,1f));
        line(intro,"NOVA PANEL   /   0.6.1",12,mint,true).setLetterSpacing(.12f);
        line(intro,"Swipe right",32,ink,true).setAccessibilityHeading(true);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.nova_mark);
        title.addView(icon,d(64),d(64));
        block(page,title,0);
        line(page,"From the first page of your home screen",15,body,false);
        more = box(LinearLayout.VERTICAL);
        for (int i=0;i<3;i++) {
            final int index=i;
            LinearLayout row = cards[i] = box(LinearLayout.HORIZONTAL);
            row.setPadding(d(18),d(14),d(18),d(14));
            LinearLayout text = box(LinearLayout.VERTICAL);
            row.addView(text,new LinearLayout.LayoutParams(0,-2,1f));
            line(text,Provider.TITLES[i],18,ink,true);
            line(text,Provider.NOTES[i],14,body,false);
            marks[i]=line(row,"",20,mint,false);
            marks[i].setPadding(d(12),0,0,0);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                Provider.setMode(this,index);
                expanded = index != Provider.APP;
                select(index);
                update();
            });
            block(i==0 ? page : more,row,i==0?22:8);
        }
        block(page,more,0);
        extra = line(page,"",14,mint,true);
        extra.setGravity(Gravity.CENTER_VERTICAL);
        extra.setMinHeight(d(48));
        extra.setOnClickListener(v -> {
            expanded = !expanded;
            select(Provider.mode(this));
        });
        LinearLayout help = box(LinearLayout.VERTICAL);
        help.setPadding(d(18),d(14),d(18),d(18));
        help.setBackground(tile(card,0));
        block(page,help,4);
        permissionLabel = line(help,"",17,ink,true);
        setup = line(help,"",15,body,false);
        permission = action("Allow Appear on top",this::settings);
        permission.setFilterTouchesWhenObscured(true);
        block(help,permission,14);
        test = action("Preview panel",this::preview);
        test.setOnTouchListener(new Practice());
        block(help,test,14);
        addTiming(page);
        stats = line(page,"",13,mint,false);
        stats.setPadding(0,d(20),0,d(4));
        line(page,"The preview draws only loading shapes. Google controls the feed and Back. Only the optional web panels load pages inside Nova Panel.",13,body,false);
        scroll.addView(page);
        int current=Provider.mode(this);
        expanded = current != Provider.APP;
        select(current);
        setContentView(scroll);
        // The decor must exist before requesting the window insets controller.
        scroll.post(() -> {
            WindowInsetsController controller = scroll.getWindowInsetsController();
            int icons = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                      | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (controller != null) controller.setSystemBarsAppearance(night ? 0 : icons,icons);
        });
    }

    private void settings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException unavailable) {
            Toast.makeText(this,"Find Nova Panel under Special access → Appear on top.", Toast.LENGTH_LONG).show();
        }
    }
    private void update() {
        boolean allowed = Settings.canDrawOverlays(this);
        permissionLabel.setText(allowed ? "Try the swipe" : "Allow the sliding panel");
        String text = allowed ? "Choose Google in Nova Settings → Feed page, then restart Nova. Drag back before release to cancel."
            : "Appear on top lets this companion draw above other apps. Enable it for Nova Panel, then return here.";
        if (Provider.uid(this,Provider.NOVA)<0) text = "Nova Launcher not detected. " + text;
        setup.setText(text);
        permission.setVisibility(allowed ? View.GONE : View.VISIBLE);
        test.setVisibility(allowed ? View.VISIBLE : View.GONE);
        stats.setText(Provider.status + "   ·   " + Provider.swipes + " swipes");
    }

    private boolean mountDemo() {
        clearPreview();
        try {
            demo = new Panel(this,this);
            if (demo.mount()) return true;
        } catch (RuntimeException ignored) { }
        unavailable();
        return false;
    }
    private void preview() {
        if (mountDemo()) demo.open(true);
    }
    private void clearPreview() {
        Panel p = demo;
        demo = null;
        if (p != null) p.destroy();
    }
    private final class Practice implements View.OnTouchListener {
        private float x,y;
        private boolean ours, cancelled;
        private final int slop = ViewConfiguration.get(StatusActivity.this).getScaledTouchSlop();
        @Override public boolean onTouch(View v, MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (Provider.mode(StatusActivity.this) != Provider.APP) return false;
                ours = cancelled = false;
                x=e.getX(); y=e.getY();
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL || e.getPointerCount()>1) {
                if (ours && demo!=null) demo.close();
                cancelled = true;
                ours = false;
                return true;
            }
            if (cancelled) return true;
            float dx = e.getX()-x;
            if (action == MotionEvent.ACTION_MOVE) {
                if (!ours && Math.abs(dx)>slop) {
                    if (dx<0 || Math.abs(e.getY()-y)>dx || !mountDemo()) {
                        cancelled = true;
                        return true;
                    }
                    ours = true;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    demo.start(e.getDownTime());
                }
                if (ours && demo!=null) demo.move(dx/(.74f*v.getWidth()),e.getEventTime());
            }
            if (action == MotionEvent.ACTION_UP) {
                if (ours && demo!=null) {
                    demo.move(dx/(.74f*v.getWidth()),e.getEventTime());
                    demo.end(e.getEventTime());
                } else if (!ours && Math.abs(dx)<=slop && Math.abs(e.getY()-y)<=slop) v.performClick();
                v.getParent().requestDisallowInterceptTouchEvent(false);
                ours=false;
            }
            return true;
        }
    }
    float practiceProgress() { return dragProgress; }
    private float dragProgress;
    @Override public void progress(float progress) {
        dragProgress = progress;
        if (progress==0f && demo!=null) {
            Panel last=demo;
            stats.post(() -> { if (demo==last && !last.isVisible()) clearPreview(); });
        }
    }
    @Override public void unavailable() {
        stats.post(this::clearPreview);
        Toast.makeText(this,"Check Appear on top and try again.",Toast.LENGTH_SHORT).show();
    }
    @Override protected void onResume() { super.onResume(); update(); }
    @Override protected void onPause() {
        if (demo != null) {
            if (demo.inHandoff()) demo.resumed(false);
            else clearPreview();
        }
        super.onPause();
    }

    @Override protected void onDestroy() {
        clearPreview();
        super.onDestroy();
    }
}
