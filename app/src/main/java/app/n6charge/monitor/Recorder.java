package app.n6charge.monitor;

import android.app.*;
import android.content.*;
import android.os.*;

public final class Recorder extends Service {
    static final String CHANNEL="session";
    Capture capture;
    PowerManager.WakeLock lock;
    Runnable done;
    int latestCommand;
    public IBinder onBind(Intent i){return null;}
    Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,41,new Intent(this,Sessions.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,42,new Intent(this,Recorder.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("Recording charging session").setContentText("Tap to view readings")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setUsesChronometer(true)
            .addAction(new Notification.Action.Builder(null,"Stop",stop).build());
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }
    public int onStartCommand(Intent i,int flags,int id){
        latestCommand=id;
        if(i!=null && "stop".equals(i.getAction())){
            if(capture!=null)capture.stop(done);else stopSelf();
            return START_NOT_STICKY;
        }
        // A start may arrive while the previous completion is still on the main queue.
        // Only the newest command's callback may retire this service.
        done=new Runnable(){
            public void run(){if(done==this)stopSelfResult(latestCommand);}
        };
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Session recorder",NotificationManager.IMPORTANCE_LOW));
        startForeground(41,notification());
        if(lock==null){
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"N6Charge:session");
            lock.setReferenceCounted(false);
        }
        lock.acquire(4*3600000L+60000);
        capture=((ChargeApp)getApplication()).getCapture();
        capture.start(done);
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){
        if(capture!=null)capture.stop(done);
        if(lock!=null && lock.isHeld())lock.release();
        super.onDestroy();
    }
}
