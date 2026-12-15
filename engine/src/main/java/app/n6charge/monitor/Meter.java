package app.n6charge.monitor;

import java.util.Locale;

final class Meter {
    // µAh, using the device's own counter and percentage when their ratio is plausible.
    static double capacity(int pct,int charge){
        double inferred=pct>=10?charge*100.0/pct:0;
        return inferred>=4000000 && inferred<=7000000 ? inferred : 6000000;
    }
    static final class Fraction {
        int base=-1, initial,last;
        long time,prior;
        double rate,shown;
        void reset(){base=-1;}
        String read(int pct,long ms,double amps,int charge){
            if(pct>=100){reset();return "100%";}
            if(base!=pct || ms-prior>10000 || ms<prior || charge<last || (last<=0 && charge>0)){
                base=pct;initial=last=charge;time=ms;rate=shown=0;
            }
            prior=ms;
            if(charge>last && last>0 && ms>time){
                double observed=(charge-last)/(double)(ms-time);
                rate=observed<=6 ? observed : 0;
                time=ms;last=charge;
            }
            // Anchor every update to the measured gain. Never count the interpolated
            // increment a second time. Limit extrapolation when the counter stalls.
            double speed=rate>0?rate:(amps>0 && amps<25?amps/3.6:0);
            double measured=initial>0 ? (double)charge-initial:0;
            double estimate=measured+speed*Math.min(6000,ms-time);
            shown=Math.min(.99,Math.max(shown,100*estimate/capacity(pct,charge)));
            return String.format(Locale.US,"≈%.2f%%",pct+shown);
        }
    }
    static double live(int raw,double volts){
        if(raw==Integer.MIN_VALUE || raw==0 || !(volts>=2.5 && volts<=5))return Double.NaN;
        double value=Math.abs((double)raw);
        double watts=volts*value/(value<=20000?1000:1000000);
        return watts>85?Double.NaN:watts;
    }

    int last;
    long time,elapsed,gain,previous,coverage;
    double voltage,energy,previousPower,integral;
    double average,sensor,rate;
    boolean anchored;
    Meter(){reset();}
    void reset(){
        last=0;anchored=false;elapsed=gain=coverage=0;
        energy=integral=rate=0;
        average=sensor=previousPower=Double.NaN;
    }
    long minutes(int pct,int charge){
        if(pct>=100)return 0;
        if(elapsed<15000 || rate<=0 || pct<0)return -1;
        return Math.round(capacity(pct,charge)*(100-pct)/100.0*(1-Math.exp(-elapsed/90000.0))/rate/60000);
    }
    void update(boolean charging,int charge,long now,double volts,double rawW){
        if(!charging || charge<=0 || !(volts>=2.5 && volts<=5)){reset();return;}
        if(last==0 || charge<last || now<time || now-time>90000){
            reset();last=charge;time=now;return;
        }
        if(anchored){
            long gap=now-previous;
            if(gap>0 && gap<=3000 && !Double.isNaN(previousPower+rawW)){
                coverage+=gap;
                integral+=gap*(previousPower+rawW)/2;
            }
        }
        previous=now;previousPower=rawW;
        if(charge==last || now==time)return;
        long dt=now-time;
        int delta=charge-last;
        double microWh=delta*(volts+voltage)/2;
        if(anchored && microWh*3.6/dt>85)reset();
        if(!anchored){
            // The first increment can straddle an initial idle period.
            anchored=true;previousPower=rawW;previous=now;
        } else {
            gain+=delta;elapsed+=dt;energy+=microWh;
            // Time-weighted recent rate in µAh per ms for the ETA.
            double alpha=1-Math.exp(-dt/90000.0);
            rate+=alpha*(delta/(double)dt-rate);
            if(elapsed>=15000){
                average=energy*3.6/elapsed;
                sensor=coverage>=.95*elapsed?integral/coverage:Double.NaN;
            }
        }
        last=charge;time=now;voltage=volts;
    }
}
