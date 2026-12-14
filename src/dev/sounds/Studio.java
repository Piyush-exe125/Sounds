package dev.sounds;

import com.sedmelluq.discord.lavaplayer.filter.FloatPcmAudioFilter;
import com.sedmelluq.discord.lavaplayer.format.AudioDataFormat;
import dev.arbjerg.lavalink.api.AudioFilterExtension;
import kotlinx.serialization.json.*;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
public final class Studio implements AudioFilterExtension {
    private final Sounds core;
    public Studio(Sounds core){this.core=core;}
    public String getName(){return "sounds";}
    static String mode(JsonElement data){
        if(data instanceof JsonObject obj && obj.get("mode") instanceof JsonPrimitive value)
            return value.getContent().toLowerCase(Locale.ROOT);
        return "";
    }
    public boolean isEnabled(JsonElement data){
        return Master.MODES.contains(mode(data))||Set.of("balanced","night","room","limit","studio","cinema","basspro").contains(mode(data));
    }
    public FloatPcmAudioFilter build(JsonElement data,AudioDataFormat format,FloatPcmAudioFilter output){
        if(Master.MODES.contains(mode(data))){
            if(format.sampleRate!=48000)throw new IllegalArgumentException("Sounds mastering requires 48 kHz PCM");
            return new Master(mode(data),format.channelCount,output,Master.gains(data),core.monitoring?core.metrics:null);
        }
        return isEnabled(data)?new Processor(mode(data),format.sampleRate,format.channelCount,output):output;
    }

    // One gain envelope for all channels keeps the stereo image stable.
    static final class Processor implements FloatPcmAudioFilter {
        final FloatPcmAudioFilter out;
        final float[][] delay;
        final double averaging,attack,release,target;
        final boolean level,cinema,bass,studio;
        final double[] low,mid;
        final double lowRate,midRate;
        final float[][] history;
        double bassLevel;
        // Estimate inter-sample peaks at quarter-sample intervals using cubic interpolation.
        static double peak(float[] h,float d){
            double a=h[0],b=h[1],c=h[2];
            h[0]=h[1];h[1]=h[2];h[2]=d;
            double m=Math.max(Math.abs(c),Math.abs(d));
            double p=c-a,q=2*a-5*b+4*c-d,r=3*(b-c)+d-a;
            for(int j=1;j<4;j++){
                double t=j*.25;
                m=Math.max(m,Math.abs(b+.5*t*(p+t*(q+t*r))));
            }
            return m;
        }
        double power,gain=1,limit=1;
        int cursor;
        Processor(String mode,int rate,int channels,FloatPcmAudioFilter out){
            this.out=out;
            studio=mode.equals("studio");
            cinema=mode.equals("cinema");
            bass=mode.equals("basspro");
            low=new double[channels];mid=new double[channels];history=new float[channels][3];
            lowRate=1-Math.exp(-2*Math.PI*135/rate);
            midRate=1-Math.exp(-2*Math.PI*3000/rate);
            averaging=1-Math.exp(-1.0/(rate*.25));
            attack=1-Math.exp(-1.0/(rate*.012));
            release=1-Math.exp(-1.0/(rate*.45));
            target=mode.equals("night")?.105:.16;
            level=studio||mode.equals("balanced")||mode.equals("night");
            delay=(cinema||mode.equals("room"))?new float[channels*3][]:null;
            if(delay!=null)for(int j=0;j<delay.length;j++)
                delay[j]=new float[Math.max(1,rate*(new int[]{29,43,59}[j%3]+j/3)/1000)];
        }
        public void process(float[][] samples,int offset,int length)throws InterruptedException{
            for(int i=offset;i<offset+length;i++){
                double peak=0,sum=0;
                double bassPeak=0;
                if(cinema&&samples.length==2){
                    float l=samples[0][i],r=samples[1][i];
                    if(Float.isFinite(l)&&Float.isFinite(r)){
                        float side=.09f*(l-r);
                        samples[0][i]=l+side;samples[1][i]=r-side;
                    }
                }
                for(int c=0;c<samples.length;c++){
                    float x=samples[c][i];
                    if(!Float.isFinite(x))x=0;
                    if(studio||bass){
                        low[c]+=lowRate*(x-low[c]);
                        bassPeak=Math.max(bassPeak,Math.abs(low[c]));
                        if(bass)x=(float)(.82*(x+low[c]*.65/(1+5*bassLevel)));
                        else{
                            mid[c]+=midRate*(x-mid[c]);
                            x=(float)(.91*x+.13*(mid[c]-low[c])/(1+power*10));
                        }
                    }
                    if(delay!=null){
                        float wet=0;
                        for(int k=0;k<3;k++){
                            float[] line=delay[c*3+k];
                            int pos=cursor%line.length;
                            wet+=line[pos];
                            line[pos]=x+.38f*line[pos];
                        }
                        x=.87f*x+.06f*wet;
                    }
                    samples[c][i]=x;
                    sum+=(double)x*x;
                    peak=Math.max(peak,peak(history[c],x));
                }
                if(bass)bassLevel=Math.max(bassPeak,bassLevel*(1-release));
                if(delay!=null)cursor=cursor==Integer.MAX_VALUE?0:cursor+1;
                if(level){
                    power+=averaging*(sum/samples.length-power);
                    double wanted=power<.0001?1:Math.min(1.5,target/Math.sqrt(power));
                    gain+=(wanted<gain?attack:release)*(wanted-gain);
                }
                limit=Math.min(limit+release*(1-limit),.94/Math.max(.94,peak*gain));
                for(float[] channel:samples)channel[i]*=gain*limit;
            }
            out.process(samples,offset,length);
        }
        public void seekPerformed(long request,long actual){
            gain=limit=1;power=cursor=0;bassLevel=0;
            Arrays.fill(low,0);Arrays.fill(mid,0);
            for(float[] h:history)Arrays.fill(h,0);
            if(delay!=null)for(float[] line:delay)Arrays.fill(line,0);
        }
        public void flush(){}
        public void close(){}
    }
}
