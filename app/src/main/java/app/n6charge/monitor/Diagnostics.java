package app.n6charge.monitor;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import static android.os.BatteryManager.*;

public final class Diagnostics extends Activity {
    final HandlerThread worker=new HandlerThread("Battery samples");
    Handler bg;
    BatteryManager bm;
    Capture capture;
    java.util.function.Consumer<Frame> update;
    TextView output, status;
    Button pause;
    volatile boolean active;
    int run;
    long start;
    int samples,events;
    String latest="";
    final Map<String,Trace> data=new LinkedHashMap<>();
    final Map<String,String> extras=new TreeMap<>(), files=new TreeMap<>();
    final Set<String> paths=new LinkedHashSet<>();
    static final String[] roots={"power_supply/battery","power_supply/bms","oplus_chg/battery","oplus_chg/common"};
    static final String names="soc_decimal soc_decimal_rate ui_soc_decimal decimal_soc capacity_decimal capacity_raw raw_capacity capacity ui_soc soc charge_counter charge_full charge_full_design current_now current_avg voltage_now";
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView text(LinearLayout parent,String value,int size,int color){
        TextView t=new TextView(this);
        t.setTextSize(size);t.setTextColor(color);t.setText(value);t.setPadding(0,dp(6),0,dp(6));
        parent.addView(t,-1,-2);return t;
    }
    Button button(LinearLayout parent,String name){
        Button b=new Button(this);b.setText(name);b.setTextColor(Main.MINT);b.setAllCaps(false);
        parent.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        capture=((ChargeApp)getApplication()).getCapture();
        bm=getSystemService(BatteryManager.class);
        worker.start();bg=new Handler(worker.getLooper());
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundColor(Main.BG);
        body.setPadding(dp(16),dp(18),dp(16),dp(12));
        body.setOnApplyWindowInsetsListener((v,i)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(a.left+dp(16),a.top+dp(12),a.right+dp(16),a.bottom+dp(6));
            }
            return i;
        });
        text(body,"Battery diagnostics",23,Main.WHITE);
        Button sessions=new Button(this);sessions.setText("Charging session recorder  ›");sessions.setAllCaps(false);sessions.setTextColor(Main.MINT);
        body.addView(sessions,-1,-2);sessions.setOnClickListener(v->{stop();startActivity(new Intent(this,Sessions.class));});
        text(body,"Connect your charger and keep this screen open for 60 seconds. Readings stay on this phone.",14,Main.MUTED);
        status=text(body,"Starting…",15,Main.MINT);
        LinearLayout bar=new LinearLayout(this);body.addView(bar,-1,-2);
        button(bar,"Back").setOnClickListener(v->finish());
        pause=button(bar,"Pause");pause.setOnClickListener(v->{if(active)stop();else begin();});
        button(bar,"Copy report").setOnClickListener(v->{
            if(latest.isEmpty())return;
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("N6 Charge",latest));
            Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();
        });
        ScrollView scroll=new ScrollView(this);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        output=new TextView(this);output.setTextColor(Main.WHITE);output.setTextSize(13);
        output.setTypeface(Typeface.MONOSPACE);output.setLineSpacing(dp(3),1);
        output.setPadding(dp(10),dp(12),dp(10),dp(16));output.setBackgroundColor(Main.PANEL);
        scroll.addView(output,-1,-2);setContentView(body);
        begin();
    }
    void begin(){
        active=true; int token=++run;
        latest="";output.setText("Reading Android battery data…");pause.setText("Pause");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        bg.post(()->{
            data.clear();extras.clear();files.clear();paths.clear();
            samples=events=0; start=SystemClock.elapsedRealtime();
            for(String root:roots)for(String name:names.split(" "))paths.add(root+"/"+name);
        });
        registerReceiver(receiver,new IntentFilter(Intent.ACTION_BATTERY_CHANGED),null,bg);
        update=frame->bg.post(()->sample(token,frame.reading));
        capture.subscribe(update,false);
    }
    void stop(){
        if(!active)return;
        active=false;run++;capture.unsubscribe(update);unregisterReceiver(receiver);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        pause.setText("Restart");status.setText("Paused · Restart starts a new report");
    }
    @Override protected void onStop(){stop();super.onStop();}
    @Override protected void onDestroy(){worker.quitSafely();super.onDestroy();}
    void record(String key,long val){
        if(val==Integer.MIN_VALUE||val==Long.MIN_VALUE)return;
        data.computeIfAbsent(key,k->new Trace()).add(SystemClock.elapsedRealtime()-start,val);
    }
    final BroadcastReceiver receiver=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){
            if(!active)return;
            events++;
            try{
                Bundle b=i.getExtras();if(b==null)return;
                for(String k:b.keySet()){
                    if(!Trace.safeKey(k))continue;
                    Object v=b.get(k);
                    if(v instanceof Number||v instanceof Boolean){
                        extras.put(k,String.valueOf(v));
                        if(v instanceof Integer||v instanceof Long||v instanceof Short)
                            record("extra/"+k,((Number)v).longValue());
                    }else if(v instanceof String && ((String)v).matches("-?[0-9]{1,9}([.][0-9]{1,6})?"))
                        extras.put(k,(String)v);
                    else extras.put(k,"[value omitted]");
                }
            }catch(RuntimeException ignore){extras.put("bundle","partially unavailable");}
        }
    };
    void scan(){
        for(Iterator<String> it=paths.iterator();it.hasNext();){
            String key=it.next();
            try(BufferedReader in=new BufferedReader(new FileReader("/sys/class/"+key))){
                String line=in.readLine();
                if(line!=null && line.trim().matches("-?[0-9]{1,15}([.][0-9]{1,6})?")){
                    String s=line.trim();files.put(key,s);
                    if(!s.contains("."))record(key,Long.parseLong(s));
                }else files.put(key,"non-numeric");
            }catch(IOException|SecurityException e){
                String msg=String.valueOf(e.getMessage());
                files.put(key,e instanceof SecurityException||msg.contains("EACCES")||msg.contains("Permission denied")?"denied":
                    msg.contains("ENOENT")?"missing":"unavailable");
                if(samples>=5)it.remove();
            }
        }
    }
    void sample(int token,Reading reading){
        if(!active || token!=run)return;
        samples++;
        try{
            record("Charge counter (µAh)",reading.charge);
            record("Current now (raw)",reading.raw);
            record("Current avg (raw)",bm.getIntProperty(BATTERY_PROPERTY_CURRENT_AVERAGE));
            record("Capacity (%)",bm.getIntProperty(BATTERY_PROPERTY_CAPACITY));
            record("Energy (nWh)",bm.getLongProperty(BATTERY_PROPERTY_ENERGY_COUNTER));
        }catch(RuntimeException ignored){}
        if(samples==1 || samples%5==0)scan();
        long seconds=(SystemClock.elapsedRealtime()-start)/1000;
        String report=report(seconds);
        runOnUiThread(()->{
            if(token!=run)return;
            latest=report;output.setText(report);
            status.setText(seconds+" s  ·  "+(seconds>=60?"Ready to copy":"Sampling once per second"));
            if(seconds>=120){stop();status.setText("2 minutes complete · Ready to copy");}
        });
    }
    String report(long seconds){
        StringBuilder b=new StringBuilder("N6 Charge 2.0  /  Android API "+Build.VERSION.SDK_INT+"\n");
        b.append(seconds+" s · "+samples+" samples · "+events+" battery broadcasts\n");
        b.append("\nANDROID · raw, before calibration\n");
        for(String k:new String[]{"Charge counter (µAh)","Current now (raw)","Current avg (raw)","Capacity (%)","Energy (nWh)"}){
            Trace t=data.get(k);b.append(k+"  "+(t==null?"unavailable":t.summary())+"\n");
            if(k.startsWith("Charge") && t!=null)b.append("First readings  "+t.history+"\n");
        }
        b.append("\nBATTERY_CHANGED · last values\n");
        for(String k:extras.keySet())field(b,k,"extra/"+k,extras.get(k));
        b.append("\nDRIVER FILES · /sys/class/\n");
        int denied=0,missing=0,other=0;
        for(String k:files.keySet()){
            String s=files.get(k);
            if(s.equals("denied"))denied++;
            else if(s.equals("missing"))missing++;
            else if(s.equals("unavailable"))other++;
            else field(b,k,k,s);
        }
        b.append(denied+" denied · "+missing+" missing · "+other+" unavailable\n");
        b.append("Checked under "+Arrays.toString(roots)+"\nFields: "+names+"\n");
        b.append("\nMinimum step and intervals are observed changes only. Driver units are vendor specific.");
        return b.toString();
    }
    void field(StringBuilder b,String name,String key,String val){
        Trace t=data.get(key);
        b.append(name+" = "+(t!=null && t.changes>0?t.summary():val)+"\n");
        if(t!=null && t.changes>0 && name.toLowerCase(Locale.US).matches(".*(decimal|soc|capacity|level|percent).*"))
            b.append(t.history+"\n");
    }
}
