package app.n6charge.monitor;

import java.util.Locale;

// All times are milliseconds relative to the start. Sensor and counter
// measurements are compared only across the same continuous intervals.
final class Session {
    // Missing readings use NaN; a negative ETA means no forecast yet.
    static final class Result {
        public final double multiplier, displayW, sensorW, counterW, matchedW, ratio;
        public final long eta, interval, active, paused, gaps;
        public final int delta;
        public final boolean mixed;

        private Result(Session session, double sensorW, double counterW, double matchedW,
                       long eta, long interval, int delta, boolean mixed) {
            this.multiplier = session.multiplier;
            this.sensorW = sensorW;
            this.displayW = sensorW * multiplier;
            this.counterW = counterW;
            this.matchedW = matchedW;
            this.ratio = session.ratio();
            this.eta = eta;
            this.interval = interval;
            this.active = session.active;
            this.paused = session.paused;
            this.gaps = session.gaps;
            this.delta = delta;
            this.mixed = mixed;
        }
    }
    final Meter meter=new Meter();
    interface Model {
        double observe(boolean charging,int pct,int q,double v,double watts);
        long forecast(Meter meter,int pct,int q);
    }
    final Model model;
    double multiplier=Calibration.SEED,displayEnergy,lastFactor,displayWindow;
    Session(Model algorithm){model=algorithm;}
    long prev=-1,active,paused,gaps,elapsed,firstETA=-1,predicted=-1,firstActive,anchor=-1;
    int first=-1,pct,rows,basePct,baseQ,lastQ,changes,pauses,peak=Integer.MIN_VALUE;
    double lastPower,window,rawEnergy,matchedEnergy,totalEnergy,screenEnergy[]=new double[2];
    long screenTime[]=new long[2],measured,matched;
    boolean wasCharging,wasOn,valid,mixed,complete;
    double capacity=Double.NaN;
    static String dur(long ms){return String.format(Locale.US,"%d:%02d",ms/60000,ms/1000%60);}
    static String w(double energy,long dt){return dt<1000?"—":String.format(Locale.US,"%.2f W",energy/dt);}
    double ratio(){return matched>=30000 && rawEnergy>0 ? matchedEnergy/rawEnergy:Double.NaN;}
    Result add(long now,int level,int plug,int status,boolean charging,boolean on,int temp,int mv,int raw,int q){
        rows++;pct=level;elapsed=now;
        if(first<0 && pct>=0)first=pct;
        if(temp!=Integer.MIN_VALUE)peak=Math.max(peak,temp);
        long dt=prev<0?0:now-prev;
        if(dt>3000)gaps+=dt;
        else if(wasCharging)active+=dt;
        else if(prev>=0)paused+=dt;
        if(wasCharging && !charging && pct<100)pauses++;
        double volts=mv/1000.,power=Meter.live(raw,volts);
        boolean ok=charging && q>0 && mv>=2500 && mv<=5000;
        if(dt>3000 || !ok || q<lastQ || (anchor>=0 && now-anchor>90000)){
            anchor=-1;lastQ=0;meter.reset();
        }
        if(dt>3000 || !charging){baseQ=0;}
        if(ok && (baseQ<=0 || q<baseQ || pct<basePct)){
            baseQ=q;basePct=pct;
        }
        if(ok && pct-basePct>=10 && q>baseQ)
            capacity=(q-baseQ)*.1/(pct-basePct);
        meter.update(ok,q,now,volts,power);
        multiplier=model.observe(ok,pct,q,volts,power);
        long eta=model.forecast(meter,pct,q);
        if(firstETA<0 && eta>=0 && pct<100){
            firstETA=now;firstActive=active;predicted=eta;
        }
        boolean intervalMixed=false;
        int delta=0;long interval=0;double counter=Double.NaN,mean=Double.NaN;
        if(ok){
            if(anchor>=0){
                if(on!=wasOn)mixed=true;
                if(Double.isNaN(power+lastPower))valid=false;
                else {
                    window+=dt*(lastPower+power)/2;
                    displayWindow+=dt*(lastPower*lastFactor+power*multiplier)/2;
                }
            }
            if(q>lastQ && lastQ>0){
                if(anchor>=0 && now>anchor){
                    intervalMixed=mixed;
                    delta=q-lastQ;interval=now-anchor;
                    double e=delta*3.6*(anchorV+volts)/2;
                    if(e/interval<=85){
                        counter=e/interval;measured+=interval;totalEnergy+=e;changes++;
                        if(!mixed){
                            int s=on?1:0;screenTime[s]+=interval;screenEnergy[s]+=e;
                        }
                        if(valid && window>0){
                            displayEnergy+=displayWindow;mean=window/interval;rawEnergy+=window;matchedEnergy+=e;matched+=interval;
                        }
                    }
                }
                anchor=now;anchorV=volts;window=displayWindow=0;valid=!Double.isNaN(power);mixed=false;
            }
            lastQ=q;
        }
        prev=now;lastPower=power;lastFactor=multiplier;wasOn=on;wasCharging=charging;complete=pct==100;
        return new Result(this, charging ? power : Double.NaN, counter, mean,
                          eta, interval, delta, intervalMixed);
    }
    double anchorV;
    String summary(){
        String eta=firstETA<0?"Waiting for charge gain":predicted+" min at "+dur(firstETA);
        if(complete && firstETA>=0)eta+="\nActual from then   "+dur(active-firstActive)+" active · "+dur(elapsed-firstETA)+" total";
        return "N6 Charge 2.0   ·   "+rows+" samples\n"+first+"% → "+pct+"%   ·   "+dur(elapsed)+" elapsed\n"+
            dur(active)+" charging   ·   "+dur(paused)+" idle\nPauses   "+pauses+"   ·   Sampling gaps   "+dur(gaps)+"\n\n"+
            "Counter average   "+w(totalEnergy,measured)+"\n"+
            "Matched interval   "+dur(matched)+"\nCounter   "+w(matchedEnergy,matched)+"\nSensor 1×   "+w(rawEnergy,matched)+
            "\nSensor · automatic   "+w(displayEnergy,matched)+
            "\nCounter ÷ 1× sensor   "+(Double.isNaN(ratio())?"waiting for 30 s":String.format(Locale.US,"%.2f×",ratio()))+
            "\n\nScreen on   "+w(screenEnergy[1],screenTime[1])+"   ·   "+dur(screenTime[1])+
            "\nScreen off   "+w(screenEnergy[0],screenTime[0])+"   ·   "+dur(screenTime[0])+
            "\nPeak temperature   "+(peak==Integer.MIN_VALUE?"—":peak/10.+" °C")+
            "\nCapacity estimate   "+(Double.isNaN(capacity)?"needs 10% gain":Math.round(capacity)+" mAh")+
            "\n\nFirst ETA   "+eta;
    }
}
