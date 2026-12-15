package app.n6charge.monitor;

import java.util.Locale;

// Record raw readings without applying either of the display corrections.
final class Trace {
    long first, last, step=Long.MAX_VALUE, since, changed;
    int changes, count;
    StringBuilder history=new StringBuilder();
    void add(long time, long value){
        if(count++==0){first=last=value; since=changed=time;}
        if(value!=last){
            changes++;
            step=Math.min(step,Math.abs(value-last));
            last=value;changed=time;
        }
        if((changes==0 && count==1 || changed==time && changes>0) && history.length()<220)
            history.append(time).append("ms=").append(value).append(" ");
    }
    String summary(){
        if(count==0)return "Unavailable";
        if(changes==0)return last+" (no change)";
        return last+" ("+changes+" changes, min step "+step+
            ", mean interval "+String.format(Locale.US,"%.2f",(changed-since)/1000.0/changes)+" s)";
    }
    static boolean safeKey(String key){
        return key.matches("[a-zA-Z0-9_.-]{1,80}") &&
            !key.toLowerCase(Locale.US).matches(".*(serial|imei|iccid|token|address|uuid|identifier|android_id|device_id|battery_id|mac_addr).*");
    }
}
