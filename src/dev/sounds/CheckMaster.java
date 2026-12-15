package dev.sounds;
import java.util.*;
import com.sedmelluq.discord.lavaplayer.filter.FloatPcmAudioFilter;

final class CheckMaster {
    static class Sink implements FloatPcmAudioFilter{
        int samples;
        public void process(float[][] b,int offset,int count){
            for(float[] ch:b)for(int i=offset;i<offset+count;i++)
                if(!Float.isFinite(ch[i])||Math.abs(ch[i])>.88001)throw new AssertionError("unbounded sample");
            samples+=count;
        }
        public void flush(){}
        public void close(){}
        public void seekPerformed(long a,long b){}
    }
    static void test()throws Exception{
        var stats=new Meter.Stats();
        stats.adaptive=true;
        if(stats.bufferDuration(10000)!=10000)throw new AssertionError();
        stats.delayed();
        if(stats.bufferDuration(10000)!=12000||stats.bufferDuration(14800)!=15000||
            stats.bufferDuration(20000)!=20000)throw new AssertionError("adaptive bound");
        for(String mode:Master.MODES){
            var sink=new Sink();
            var metrics=new Master.Metrics();
            double[] gains=new double[20];gains[10]=6;
            var f=new Master(mode,2,sink,gains,metrics);
            float[][] data=new float[2][962];
            for(int block=0;block<100;block++){
                for(int i=1;i<=960;i++)data[0][i]=data[1][i]=(float)(.1*Math.sin(2*Math.PI*(i-1)/48));
                f.process(data,1,960);
                if(data[0][0]!=0||data[1][961]!=0)throw new AssertionError("bounds");
            }
            if(mode.equals("studiopro")&&Math.abs(f.lufs+20)>.3)throw new AssertionError("K weighting "+f.lufs);
            if(f.custom&&Math.abs(data[0][23]-.1995)>.003)throw new AssertionError("EQ center");
            metrics.ceiling=.5;
            data[0][2]=10;data[1][1]=Float.NaN;
            f.process(data,1,960);
            for(var channel:data)for(float x:channel)if(Math.abs(x)>.50001)throw new AssertionError("headroom");
            if(metrics.limited.sum()==0||metrics.over.sum()==0)throw new AssertionError("limiter");
            f.flush();f.flush();
            if(sink.samples!=96970)throw new AssertionError("tail");
            f.seekPerformed(0,0);
            for(var ch:data)Arrays.fill(ch,0);
            f.process(data,1,960);
            for(var ch:data)for(float x:ch)if(x!=0)throw new AssertionError("seek leak");
        }
        System.out.println("Mastering modes, K weighting, 1 kHz EQ, limiter, flush and seek passed");
    }
}
