package app.n6charge.monitor;

import java.util.Arrays;

// Layout dimensions use the space left after system bars, in dp.
final class Dashboard {
    final boolean wide;
    final int margin,hero,space;
    Dashboard(int width,int height){
        wide=width>=560;
        margin=Math.max(wide?20:14,(width-(wide?1080:500))/2);
        space=wide?14:10;
        int column=(width-2*margin-space)/2;
        hero=wide?Math.min(column,Math.max(182,Math.min(342,height-442))):184;
    }

    // Real one-second samples. Store pre-correction watts for consistent scaling.
    static final class History {
        final double[] values=new double[60];
        long end=-1;
        History(){clear();}
        void clear(){Arrays.fill(values,Double.NaN);end=-1;}
        void put(long second,double watts){
            if(second<end || second-end>=60)clear();
            for(long i=Math.max(0,Math.max(second-59,end+1));i<second;i++)values[(int)(i%60)]=Double.NaN;
            end=second;
            values[(int)(second%60)]=watts;
        }
        double peak(){
            double high=Double.NaN;
            for(double n:values)if(!Double.isNaN(n)&&(Double.isNaN(high)||n>high))high=n;
            return high;
        }
        double at(int x){
            long t=end-59+x;
            return t<0?Double.NaN:values[(int)(t%60)];
        }
    }
}
