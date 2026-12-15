package app.n6charge.monitor;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import static android.os.BatteryManager.*;

public final class Main extends Activity {
    static final int BG=0xff081918, PANEL=0xff122b29, MINT=0xff80f5c5, WHITE=0xfff1faf7, MUTED=0xffadc6c0;
    Capture capture;
    Frame frame;
    final java.util.function.Consumer<Frame> update=this::read;
    TextView percent, state, live, average, eta, note;
    Ring ring;
    Switch monitor;
    TextView learningInfo, confidence;
    final Meter.Fraction fraction=new Meter.Fraction();
    void enableMonitor(){
        if(!getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()){
            monitor.setChecked(false);
            Toast.makeText(this,"Allow notifications in Android settings first",Toast.LENGTH_LONG).show();
            return;
        }
        startForegroundService(new Intent(this,Monitor.class));
        monitor.setChecked(true);
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] result){
        super.onRequestPermissionsResult(code,names,result);
        if(code==21 && result.length>0 && result[0]==0)enableMonitor();
        else monitor.setChecked(false);
    }
    TextView liveTitle,inputInfo;
    int temp,cycles,maxMv,maxMa;
    int pct=-1, status, plug;
    double volts;
    boolean visible;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable shape(int color,int radius){
        GradientDrawable g=new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radius)); return g;
    }
    LinearLayout box(boolean row){
        LinearLayout b=new LinearLayout(this);
        b.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        return b;
    }
    TextView label(LinearLayout parent,String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value); t.setTextColor(color); t.setTextSize(size);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER); t.setIncludeFontPadding(false);
        t.setFontFeatureSettings("tnum");
        parent.addView(t,-1,-2); return t;
    }
    void gap(LinearLayout b,int size){b.addView(new View(this),1,dp(size));}
    final Dashboard.History history=new Dashboard.History();
    LinearLayout body,settings,detailPanel;
    ScrollView scroll;
    Button settingsBtn,recorder;
    TextView heat,voltageLabel,cycleLabel,limit,trendCaption;
    Trend trend;
    boolean expanded,showDetails;
    int lastWidth,lastHeight;
    static final int SOFT=0xff173633, BLUE=0xffa8dbff;
    class Trend extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Trend(){super(Main.this);p.setStrokeCap(Paint.Cap.ROUND);}
        protected void onDraw(Canvas c){
            float w=getWidth()-dp(10),h=getHeight()-dp(12);
            if(w<=0||h<=0)return;
            c.translate(dp(5),dp(6));
            double max=1;
            for(double v:history.values)if(!Double.isNaN(v))max=Math.max(max,v*1.16);
            p.setColor(0xff315651);p.setStrokeWidth(dp(1));
            for(int i=0;i<=2;i++)c.drawLine(0,h*i/2,w,h*i/2,p);
            float lastX=-1,lastY=0;
            for(int i=0;i<60;i++){
                double n=history.at(i);
                if(Double.isNaN(n)){lastX=-1;continue;}
                float x=i*w/59,y=(float)(h*(1-n/max));
                if(lastX>=0){
                    p.setStrokeWidth(dp(2));p.setColor(MINT);
                    c.drawLine(lastX,lastY,x,y,p);
                }
                p.setColor(MINT);c.drawCircle(x,y,i==59?dp(4):dp(1),p);
                lastX=x;lastY=y;
            }
        }
    }
    Button action(String name,int bg,int fg){
        Button b=new Button(this);b.setText(name);b.setAllCaps(false);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(8),dp(6),dp(8),dp(6));
        b.setMinHeight(dp(48));b.setTextSize(15);b.setTextColor(fg);
        b.setBackground(shape(bg,16));return b;
    }
    void column(LinearLayout row,View child,int height){
        child.setMinimumHeight(height>0?height:0);
        row.addView(child,new LinearLayout.LayoutParams(0,-2,1));
    }
    void gutter(LinearLayout row,int n){row.addView(new View(this),dp(n),1);}
    void fit(TextView t,int h,int max){
        t.setSingleLine();t.setHorizontallyScrolling(false);t.setHeight(dp(h));
        t.setAutoSizeTextTypeUniformWithConfiguration(10,max,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
    }
    TextView reading(LinearLayout row,String name,int size,int minHeight,int color){
        LinearLayout cell=box(false);
        cell.setPadding(dp(5),dp(10),dp(5),dp(10));
        cell.setBackground(shape(PANEL,20));
        column(row,cell,dp(minHeight));
        TextView title=label(cell,name,14,MUTED,false);
        fit(title,20,14);gap(cell,4);
        TextView value=label(cell,"—",size,color,true);
        fit(value,size+10,size);
        return value;
    }
    void settingsVisible(boolean show){
        if(show && frame!=null)learningInfo.setText(frame.report);
        expanded=show;settings.setVisibility(show?View.VISIBLE:View.GONE);
        settingsBtn.setText(show?"Done":"Settings");
    }
    void buildDashboard(int width,int height){
        if(width<=0 || height<=0 || (lastWidth==width && lastHeight==height))return;
        lastWidth=width;lastHeight=height;
        Dashboard d=new Dashboard(width,height);
        int g=d.space;
        boolean wide=d.wide;
        body.removeAllViews();
        body.setPadding(dp(d.margin),dp(12),dp(d.margin),dp(16));
        LinearLayout header=box(true);body.addView(header,-1,-2);
        TextView brand=label(header,"N6 CHARGE",16,MINT,true);
        brand.setLetterSpacing(.15f);brand.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        brand.setLayoutParams(new LinearLayout.LayoutParams(0,dp(48),1));
        fit(brand,48,16);
        settingsBtn=action("Settings",SOFT,WHITE);
        header.addView(settingsBtn,dp(100),-2);
        settingsBtn.setOnClickListener(v->settingsVisible(!expanded));
        gap(body,g);
        if(settings.getParent()!=null)((ViewGroup)settings.getParent()).removeView(settings);
        body.addView(settings,-1,-2);settingsVisible(expanded);
        LinearLayout top=box(wide);body.addView(top,-1,-2);
        LinearLayout gauge=box(false),powerCard=box(false);
        if(wide){
            gauge.setBackground(shape(PANEL,24));powerCard.setBackground(shape(SOFT,24));
            column(top,gauge,dp(d.hero));gutter(top,g);column(top,powerCard,dp(d.hero));
        }else{
            top.addView(gauge,-1,-2);top.addView(powerCard,-1,-2);
        }
        ring=new Ring();gauge.addView(ring,-1,dp(d.hero-(wide?14:0)));
        LinearLayout center=box(false);ring.addView(center,-1,-1);
        int diameter=d.hero-(wide?14:0);
        percent=label(center,"—",48,WHITE,true);
        fit(percent,diameter/3,diameter/4);
        percent.setLayoutParams(new LinearLayout.LayoutParams(dp((diameter-32)*85/100),dp(diameter/3)));
        state=label(center,"Checking",15,MUTED,false);
        fit(state,22,16);
        powerCard.setPadding(dp(14),dp(wide?10:2),dp(14),dp(wide?10:2));
        liveTitle=label(powerCard,"Live battery power",15,MUTED,false);
        fit(liveTitle,22,16);
        live=label(powerCard,"—",54,MINT,true);
        fit(live,wide?Math.min(98,d.hero/3):66,wide?68:52);
        trend=new Trend();
        trendCaption=label(powerCard,"Last 60 seconds",12,MUTED,false);
        fit(trendCaption,18,12);
        if(wide){
            powerCard.addView(trend,2,new LinearLayout.LayoutParams(-1,dp(Math.max(48,d.hero/3-10))));
        }else trendCaption.setVisibility(View.GONE);
        gap(body,g);
        LinearLayout row=box(true);body.addView(row,-1,-2);
        average=reading(row,"Average power",wide?36:26,wide?98:86,WHITE);
        gutter(row,g);
        eta=reading(row,"Time to full",wide?36:26,wide?98:86,BLUE);
        gap(body,g);
        note=label(body,"",14,MUTED,false);note.setLineSpacing(dp(3),1);
        note.setMinHeight(dp(38));
        confidence=label(body,"",13,MINT,false);
        confidence.setPadding(0,dp(4),0,0);
        gap(body,g);
        if(!wide){
            Button toggle=action(showDetails?"Hide battery details":"Show battery details",PANEL,WHITE);
            body.addView(toggle,-1,-2);
            toggle.setOnClickListener(v->{
                showDetails=!showDetails;
                detailPanel.setVisibility(showDetails?View.VISIBLE:View.GONE);
                if(showDetails)detailPanel.post(()->detailPanel.requestRectangleOnScreen(new Rect(0,0,detailPanel.getWidth(),detailPanel.getHeight())));
                toggle.setText(showDetails?"Hide battery details":"Show battery details");
            });
        }
        detailPanel=box(false);body.addView(detailPanel,-1,-2);
        detailPanel.setVisibility(wide||showDetails?View.VISIBLE:View.GONE);
        if(!wide)gap(detailPanel,g);
        LinearLayout cells=box(true);detailPanel.addView(cells,-1,-2);
        heat=reading(cells,"Temperature",22,82,WHITE);gutter(cells,g);
        voltageLabel=reading(cells,"Battery voltage",22,82,WHITE);
        if(wide)gutter(cells,g);
        else {gap(detailPanel,g);cells=box(true);detailPanel.addView(cells,-1,-2);}
        cycleLabel=reading(cells,"Cycles",22,82,WHITE);gutter(cells,g);
        limit=reading(cells,"Input limit",22,82,WHITE);
        gap(body,g);
        LinearLayout nav=box(true);body.addView(nav,-1,-2);
        recorder=action("Session recorder",MINT,BG);column(nav,recorder,dp(50));
        recorder.setOnClickListener(v->startActivity(new Intent(this,Sessions.class).putExtra("dashboard",true)));
        gutter(nav,g);
        Button diag=action("Diagnostics",SOFT,WHITE);column(nav,diag,dp(50));
        diag.setOnClickListener(v->startActivity(new Intent(this,Diagnostics.class)));
        if(visible)render();
        scroll.scrollTo(0,0);
    }
    void resize(){
        float density=getResources().getDisplayMetrics().density;
        buildDashboard(Math.round((scroll.getWidth()-scroll.getPaddingLeft()-scroll.getPaddingRight())/density),
            Math.round((scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom())/density));
    }
    class Ring extends FrameLayout {
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Ring(){super(Main.this);setWillNotDraw(false);
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(dp(10));}
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)-dp(9);
            p.setColor(0xff21433f);
            canvas.drawArc(x-r,y-r,x+r,y+r,130,280,false,p);
            p.setColor(MINT);
            if(pct>0) canvas.drawArc(x-r,y-r,x+r,y+r,130,2.8f*pct,false,p);
        }
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        capture=((ChargeApp)getApplication()).getCapture();
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                Insets a=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(a.left,a.top,a.right,a.bottom);
            }
            scroll.post(this::resize);
            return insets;
        });
        body=box(false);
        scroll.addView(body,-1,-2);
        settings=box(false);
        settings.setPadding(dp(16),dp(4),dp(16),dp(12));
        settings.setBackground(shape(PANEL,18));
        learningInfo=label(settings,"",14,WHITE,false);
        learningInfo.setLineSpacing(dp(4),1);
        gap(settings,6);
        Button reset=action("Clear learned history",SOFT,MINT);
        reset.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
            .setTitle("Clear learned history?")
            .setMessage("This clears calibration and charging speed history. Automatic learning starts again at 1.91×. Your recording stays saved.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Clear",(dialog,which)->capture.reset()).show());
        settings.addView(reset,-1,-2);
        monitor=new Switch(this);
        monitor.setText("Show watts on plug-in");
        monitor.setTextColor(WHITE);
        monitor.setTextSize(15);
        monitor.setMinHeight(dp(48));
        monitor.setSwitchPadding(dp(16));
        monitor.setChecked(Monitor.running);
        monitor.setOnClickListener(v->{
            if(!monitor.isChecked())stopService(new Intent(this,Monitor.class));
            else if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},21);
            else enableMonitor();
        });
        settings.addView(monitor,-1,-2);
        label(settings,"30-second reading · Ongoing monitor notification",12,MUTED,false);
        gap(settings,8);
        inputInfo=label(settings,"",14,WHITE,false);
        android.content.res.Configuration config=getResources().getConfiguration();
        buildDashboard(Math.max(200,config.screenWidthDp),Math.max(250,config.screenHeightDp));
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->scroll.post(this::resize));
        setContentView(scroll);
    }
    void read(Frame value){
        if(!visible)return;
        frame=value;
        Reading r=value.reading;
        if(plug!=r.plug || r.status!=BATTERY_STATUS_CHARGING){fraction.reset();history.clear();}
        pct=r.pct;temp=r.temp;cycles=r.cycles;maxMv=r.maxMv;maxMa=r.maxMa;
        plug=r.plug;status=r.status;volts=r.volts;
        render();
    }
    static String watts(double v){return Double.isNaN(v)?"—":String.format(Locale.US,"%.1f W",v);}
    static String duration(long m){
        if(m<0)return "—";
        if(m<1)return "<1 min";
        if(m<60)return m+" min";
        return m/60+"h "+m%60+"m";
    }
    void render(){
        if(frame==null)return;
        heat.setText(temp==Integer.MIN_VALUE?"—":String.format(Locale.US,"%.1f °C",temp/10.));
        voltageLabel.setText(volts<=0?"—":String.format(Locale.US,"%.2f V",volts));
        cycleLabel.setText(cycles<0?"—":String.valueOf(cycles));
        boolean hasLimit=plug!=0 && maxMv>0 && maxMa>0;
        limit.setText(hasLimit?watts(maxMv/1e6*(maxMa/1e6)):"—");
        inputInfo.setText(hasLimit?String.format(Locale.US,"Reported input limit  ·  %.2f V × %.2f A",maxMv/1e6,maxMa/1e6):"Input limit unavailable");
        String rec=frame.recording?"Recording • View":"Session recorder";
        if(!rec.contentEquals(recorder.getText()))recorder.setText(rec);
        double factor=frame.factor;
        liveTitle.setText(String.format(Locale.US,"Live battery power · %.2f×",factor));
        confidence.setText(frame.confidence);
        if(expanded)learningInfo.setText(frame.report);
        ring.invalidate();
        boolean full=pct==100;
        boolean charging=!full && plug!=0 && status==BATTERY_STATUS_CHARGING && pct>=0;
        state.setText(full?"Full":charging?"Charging":plug==0?"Unplugged":"Paused");
        if(!charging){
            fraction.reset();history.clear();trend.invalidate();trendCaption.setText("Last 60 seconds");
            percent.setText(pct<0?"—":pct+"%");
            live.setText("—");average.setText("—");eta.setText(full?"Full":"—");
            note.setText(full?"Battery fully charged.":plug==0?"Connect a charger to start measuring.":"Waiting for charging to resume.");
            return;
        }
        double power=frame.reading.power;
        live.setText(watts(power*factor));
        long now=frame.reading.now;
        history.put(now/1000,power);
        trend.invalidate();
        double peak=history.peak();
        trendCaption.setText(Double.isNaN(peak)?"Last 60 seconds":"60 s peak  ·  "+watts(peak*factor));
        int charge=frame.reading.charge;
        percent.setText(fraction.read(pct,now,power*factor/volts,charge));
        long sec=frame.elapsed/1000;
        double sensor=frame.sensor*factor;
        average.setText(watts(frame.average));
        long mins=frame.eta;
        boolean android=frame.androidEta;
        eta.setText(duration(mins));
        String summary;
        if(charge<=0 || volts<2.5 || volts>5)summary="Counter or voltage unavailable";
        else if(!frame.anchored)summary="Waiting for charge to increase";
        else if(Double.isNaN(frame.average))summary="Measuring charge gain · "+sec+" of 15 s";
        else summary=String.format(Locale.US,"Counter  ·  +%.1f mAh in %d:%02d",frame.gain/1000.,sec/60,sec%60);
        if(android)summary+="  ·  Android ETA";
        if(!Double.isNaN(sensor))summary+="\nSensor average  ·  "+watts(sensor);
        note.setText(summary);
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        lastWidth=0;
        scroll.post(this::resize);
    }
    @Override protected void onStart(){
        super.onStart();visible=true;monitor.setChecked(Monitor.running);
        capture.subscribe(update,true);
    }
    @Override protected void onStop(){visible=false;capture.unsubscribe(update);super.onStop();}
}
