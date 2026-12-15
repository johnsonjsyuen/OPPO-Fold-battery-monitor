package app.n6charge.monitor;
import android.app.*;
import android.content.*;
import android.os.*;
import static android.os.BatteryManager.*;

public final class Monitor extends Service {
    static boolean running;
    static final String ID="standby", LIVE="connected";
    final Meter.Fraction fraction=new Meter.Fraction();
    final Handler h=new Handler(Looper.getMainLooper());
    NotificationManager nm;
    Capture capture;
    final java.util.function.Consumer<Frame> update=this::show;
    final Runnable expire=this::hide;
    boolean showing;
    boolean plugged;
    public IBinder onBind(Intent i){return null;}
    Notification card(String channel,String title,String body){
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,Main.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,channel)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title).setContentText(body).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true)
            .setShowWhen(false).setOngoing(channel.equals(ID));
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }
    public void onCreate(){
        super.onCreate();
        nm=getSystemService(NotificationManager.class);
        capture=((ChargeApp)getApplication()).getCapture();
        nm.createNotificationChannel(new NotificationChannel(ID,"Plug-in monitor",NotificationManager.IMPORTANCE_LOW));
        NotificationChannel c=new NotificationChannel(LIVE,"Charging readings",NotificationManager.IMPORTANCE_HIGH);
        c.setSound(null,null);
        nm.createNotificationChannel(c);
        startForeground(10,card(ID,"N6 Charge · Monitoring","Tap to manage plug-in readings"));
        running=true;
        registerReceiver(receiver,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
    public int onStartCommand(Intent i,int flags,int id){return START_STICKY;}
    final BroadcastReceiver receiver=new BroadcastReceiver(){
        public void onReceive(Context ctx,Intent i){
            boolean next=i.getIntExtra(EXTRA_PLUGGED,0)!=0;
            if(next==plugged)return;
            plugged=next;
            if(next){
                fraction.reset();
                showing=true;
                capture.subscribe(update,false);
                h.postDelayed(expire,30000);
            }else hide();
        }
    };
    void hide(){
        showing=false;
        capture.unsubscribe(update);
        h.removeCallbacks(expire);
        nm.cancel(11);
    }
    void show(Frame frame){
        if(!showing)return;
        Reading r=frame.reading;
        if(r.plug==0)return;
        double watts=r.power*frame.factor;
        boolean charging=r.status==BATTERY_STATUS_CHARGING && r.pct>=0 && r.pct<100;
        if(!charging)fraction.reset();
        String pct=charging ? fraction.read(r.pct,r.now,watts/r.volts,r.charge) : r.pct<0?"—":r.pct+"%";
        String title=pct+"  ·  "+(charging? Main.watts(watts)+String.format(java.util.Locale.US," (%.2f×)",frame.factor):r.pct>=100?"Full":"Connected");
        nm.notify(11,card(LIVE,title,"N6 Charge · ≈ indicates an estimate"));
    }
    public void onDestroy(){
        running=false;hide();unregisterReceiver(receiver);super.onDestroy();
    }
}
