package app.n6charge.monitor;

public class Test {
 public static void main(String[] args) {
    assert Math.abs(Meter.live(-2050,4.1)-8.405)<.001;
    assert Math.abs(Meter.live(2050000,4.1)-8.405)<.001;
    assert Double.isNaN(Meter.live(Integer.MIN_VALUE,4));
    assert Double.isNaN(Meter.live(0,4));
    Meter m = new Meter();
    // Idle sample followed by the observed counter increments.
    m.update(false,4430000,0,4.371,0);
    m.update(true,4430000,16231,4.371,8.7);
    int[] times={22125,27155,32185,37212,42238,47272,52303,57328,62356,68386,73418,78446,83475};
    int[] mah={4431,4436,4441,4446,4451,4456,4461,4467,4473,4479,4484,4489,4494};
    for(int i=0;i<times.length;i++)m.update(true,mah[i]*1000,times[i],4.371,8.7);
    assert m.elapsed==61350 && m.gain==63000;
    assert Math.abs(m.average-16.1588068)<.0001;
    assert m.minutes(82,4494000)==16;
    System.out.println("Replay "+m.average+" W, ETA "+m.minutes(82,4494000)+" min");
    assert Double.isNaN(m.sensor);
    m.update(false,4494000,88000,4.371,0);
    assert Double.isNaN(m.average) && m.minutes(82,4494000)==-1;
    for(int i=0;i<=25;i++)m.update(true,4500000+i/5*5000,100000+i*1000,4,8);
    assert m.elapsed==20000 && Math.abs(m.average-14.4)<.001;
    assert m.sensor==8;
    assert m.minutes(100,4525000)==0;
    m.update(true,4525000,230000,4,8);
    assert Double.isNaN(m.average);
    m.update(true,Integer.MIN_VALUE,231000,4,8);
    assert !m.anchored;
    Meter.Fraction f=new Meter.Fraction();
    assert f.read(80,0,4.32,4800000).equals("≈80.00%");
    assert f.read(80,1000,4.32,4800000).equals("≈80.02%");
    assert f.read(80,5000,4.32,4806000).equals("≈80.10%");
    assert f.read(80,6000,4.32,4806000).equals("≈80.12%");
    assert f.read(81,7000,4.32,4860000).equals("≈81.00%");
    assert f.read(100,8000,4.32,0).equals("100%");
    Trace t=new Trace(); t.add(0,4000000);t.add(1000,4000000);t.add(2000,4000500);t.add(4000,4000700);
    assert t.changes==2 && t.step==200 && t.summary().contains("2.00 s");
    assert !Trace.safeKey("battery_serial") && Trace.safeKey("oplus_soc_decimal");
    Session.Model reference=new Session.Model(){
        public double observe(boolean active,int pct,int q,double v,double w){return 2;}
        public long forecast(Meter m,int p,int q){return m.minutes(p,q);}
    };
    Session session=new Session(reference);
    for(int i=0;i<=610;i++){
        int elapsed=Math.max(0,i-10);
        Session.Result r=session.add(i*1000L,90+elapsed/60,1,i<10?4:2,i>=10,i<120,320,4000,
            -1800,5400000+(elapsed/5)*5000);
        if(i==0){
            assert Double.isNaN(r.sensorW) && Double.isNaN(r.displayW);
            assert Double.isNaN(r.counterW) && Double.isNaN(r.matchedW);
            assert Double.isNaN(r.ratio) && r.eta<0;
            assert r.delta==0 && r.interval==0 && !r.mixed;
        }
        if(i==60){
            assert r.multiplier==2 && r.sensorW==7.2 && r.displayW==14.4;
            assert r.counterW==14.4 && r.matchedW==7.2;
            assert r.ratio==2 && r.eta==10;
            assert r.delta==5000 && r.interval==5000 && !r.mixed;
            assert r.active==50000 && r.paused==10000 && r.gaps==0;
        }
        if(i==120)assert r.mixed;
        if(i==125)assert !r.mixed;
    }
    assert session.paused==10000 && session.active==600000;
    assert session.screenTime[0]==490000 && session.screenTime[1]==100000;
    assert session.capacity==6000 && session.complete;
    assert session.firstETA==30000 && session.predicted==10;
    assert Math.abs(session.ratio()-2)<.00001;
    assert session.summary().contains("Actual from then   9:40");
    assert session.summary().startsWith("N6 Charge 2.0");
    System.out.println(session.summary());
    Session partial=new Session(reference);
    partial.add(0,50,1,2,true,false,320,4000,-1800,3000000);
    partial.add(1000,50,1,2,true,false,320,4000,-1800,3001000);
    partial.add(2000,50,1,2,true,true,320,4000,0,3001000);
    Session.Result span=partial.add(3000,50,1,2,true,false,320,4000,-1800,3003000);
    assert span.mixed && span.counterW==14.4 && Double.isNaN(span.matchedW);
    assert partial.measured==2000 && partial.matched==0;
    assert partial.screenTime[0]==0 && partial.screenTime[1]==0;
    Session interrupted=new Session(reference);
    for(int i=0;i<=80;i++){
        boolean charging=i<30 || i>=50;
        interrupted.add(i*1000,50,1,charging?2:4,charging,false,320,4000,-1800,3000000+i*1000);
    }
    assert interrupted.pauses==1 && interrupted.paused==20000;
    assert interrupted.measured==57000;
    Session.Result gap=interrupted.add(100000,51,1,2,true,false,320,4000,-1800,3100000);
    assert interrupted.gaps==20000 && interrupted.measured==57000;
    assert gap.gaps==20000 && gap.interval==0 && Double.isNaN(gap.counterW);
    assert interrupted.multiplier==2;
    Dashboard.History h=new Dashboard.History();
    h.put(40000,9.8);h.put(40002,7.2);
    assert h.at(57)==9.8 && Double.isNaN(h.at(58)) && h.at(59)==7.2;
    assert h.peak()==9.8;
    for(int width:new int[]{320,360,430,559,560,620,696,760,840,1080,1440,384}){
        for(int ht:new int[]{360,600,676,740,900}){
            Dashboard grid=new Dashboard(width,ht);
            assert grid.wide==(width>=560);
            int inside=width-grid.margin*2;
            if(grid.wide){
                assert grid.hero<=(inside-grid.space)/2;
                assert (inside-grid.space*3)/4>=115;
                if(ht>=620)assert grid.hero+414<=ht;
            }else assert inside>=grid.hero;
            assert h.at(59)==7.2;
        }
    }
    h.put(40060,6.0);assert h.peak()==7.2;
    h.put(40120,3.0);assert h.peak()==3.0 && Double.isNaN(h.at(58));
    h.clear();assert Double.isNaN(h.peak());
    Calibration model=new Calibration();
    assert model.stats[0].factor()==1.91;
    for(int i=0;i<=605;i++){
        model.sample(0,i*1000,55,3000000+i/5*5000,4,8);
        if(i==60)assert model.stats[0].duration==0;
    }
    assert model.stats[0].duration==600000;
    assert Math.abs(model.stats[0].factor()-1.8)<.0001;
    assert model.stats[0].confidence().equals("High");
    assert model.stats[1].factor()==1.91;
    assert model.stats[0].blocks==10;
    for(int i=0;i<=125;i++) model.sample(1,i*1000,89,4800000+i/5*2500,4,3.6);
    assert model.stats[1].duration==120000 && model.stats[1].factor()==2;
    assert Math.abs(model.stats[0].factor()-1.8)<.0001;
    assert model.seen[2]==120000;
    assert model.speed[2]==.5;
    Meter speed=new Meter();
    for(int i=0;i<=65;i++)speed.update(true,4000000+i/5*5000,i*1000,4,8);
    assert model.forecast(speed,80,4065000)>speed.minutes(80,4065000);
    assert model.forecast(speed,100,5400000)==0;
    assert new Calibration().forecast(speed,80,4065000)==speed.minutes(80,4065000);
    for(int i=0;i<=70;i++)model.sample(1,i*5000,92,5000000+i*5000,4,8);
    assert model.stats[2].duration==0;
    for(int i=0;i<=125;i++)model.sample(1,400000+i*1000,92,5200000+i/5*5000,4,Double.NaN);
    assert model.stats[2].duration==0;
    System.out.println("Meter, session, layout, calibration, mixed interval, gap and taper tests passed");
 }
}
