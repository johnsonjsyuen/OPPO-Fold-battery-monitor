package app.n6charge.monitor;

import java.util.Locale;

// Single shared learner. Caller serializes dashboard and recorder access.
final class Calibration {
    static final double SEED=1.91;
    static final String[] labels={"0–79%","80–89%","90–100%"};
    static int band(int level){return level<80?0:level<90?1:2;}
    static class Stats {
        double sensor,counter,mean,m2;
        long duration;
        int blocks;
        double factor(){return sensor>0?counter/sensor:SEED;}
        void accept(long ms,double s,double c){
            double ratio=c/s;
            if(!(ratio>=0.65 && ratio<=3 && c/ms>=1 && c/ms<=85))return;
            // Limit the influence of older sessions after roughly an hour.
            double keep=duration<3600000?1:Math.exp(-ms/3600000.);
            sensor=sensor*keep+s;counter=counter*keep+c;
            duration+=ms;blocks++;
            double diff=ratio-mean;mean+=diff/blocks;m2+=diff*(ratio-mean);
        }
        String confidence(){
            if(blocks<2)return "Learning";
            double cv=Math.sqrt(Math.max(0,m2)/(blocks-1))/mean;
            if(duration>=600000 && cv<=.06)return "High";
            if(duration>=180000 && cv<=.12)return "Moderate";
            return "Low";
        }
        String info(){
            return String.format(Locale.US,"%.2f× · %s · %d:%02d matched",factor(),confidence(),duration/60000,duration/1000%60);
        }
    }
    final Stats[] stats={new Stats(),new Stats(),new Stats()};
    // Late-charge rate profile in µAh/ms. Only observed bands can slow the forecast.
    static final int[] edges={80,85,88,90,92,94,96,98,100};
    final double[] speed=new double[edges.length-1];
    final long[] seen=new long[speed.length];
    int zone(int pct){
        for(int j=0;j<speed.length;j++)if(pct>=edges[j] && pct<edges[j+1])return j;
        return -1;
    }
    int range=-1,source=-1,prevQ,prevPct;
    long prev=-1,anchor=-1,blockMs;
    double prevW,anchorV,window,blockS,blockC;
    boolean changed;
    void clearWindow(){
        prev=anchor=-1;window=0;prevQ=0;
    }
    void stop(){clearWindow();blockMs=0;blockS=blockC=0;}
    void sample(int owner,long now,int pct,int q,double v,double w){
        if(pct<0 || pct>=100 || q<=0 || !(w>.05 && w<=85 && v>=2.5 && v<=5)){
            clearWindow();return;
        }
        if(source!=owner || range!=band(pct))stop();
        source=owner;range=band(pct);
        if(prev>=0 && (now<prev || now-prev>3000 || q<prevQ || pct<prevPct ||
                         (anchor>=0 && now-anchor>30000)))clearWindow();
        if(prev>=0 && anchor>=0)window+=(now-prev)*(prevW+w)*.5;
        if(prevQ>0 && q>prevQ){
            if(anchor>=0 && now>anchor){
                long dt=now-anchor;
                double e=(q-prevQ)*3.6*(anchorV+v)*.5;
                if(e/dt<=85 && window>0){
                    blockMs+=dt;blockC+=e;blockS+=window;
                    if(blockMs>=60000){
                        stats[range].accept(blockMs,blockS,blockC);
                        blockMs=0;blockS=blockC=0;changed=true;
                    }
                    int z=zone(prevPct);
                    if(z>=0 && e/dt>=1){
                        double old=Math.min(seen[z],300000);
                        speed[z]=(speed[z]*old+q-prevQ)/(old+dt);
                        seen[z]+=dt;changed=true;
                    }
                }
            }
            anchor=now;anchorV=v;window=0;
        }
        prevW=w;prev=now;prevQ=q;prevPct=pct;
    }
    // Incorporate the observed slower rates in future bands. The current
    // rate already reflects taper, so never apply a second blanket multiplier.
    long forecast(Meter meter,int pct,int q){
        long base=meter.minutes(pct,q);
        if(base<0 || pct>=100)return base;
        double rate=meter.rate/(1-Math.exp(-meter.elapsed/90000.0));
        double perPoint=Meter.capacity(pct,q)/100;
        double ms=0,projected=rate;
        for(int i=pct;i<100;i++){
            int z=zone(i);
            if(z>=0 && seen[z]>=45000 && speed[z]>0){
                double weight=Math.min(1,seen[z]/120000.0);
                double observed=Math.max(rate*.2,Math.min(rate,speed[z]));
                projected=Math.min(projected,rate*(1-weight)+observed*weight);
            }
            ms+=perPoint/projected;
        }
        return Math.round(ms/60000);
    }
}
