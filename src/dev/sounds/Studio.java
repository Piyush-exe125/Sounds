package dev.sounds;

import com.sedmelluq.discord.lavaplayer.filter.FloatPcmAudioFilter;
import com.sedmelluq.discord.lavaplayer.format.AudioDataFormat;
import dev.arbjerg.lavalink.api.AudioFilterExtension;
import kotlinx.serialization.json.*;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
public final class Studio implements AudioFilterExtension {
    public String getName(){return "sounds";}
    static String mode(JsonElement data){
        if(data instanceof JsonObject obj && obj.get("mode") instanceof JsonPrimitive value)
            return value.getContent();
        return "";
    }
    public boolean isEnabled(JsonElement data){
        return Set.of("balanced","night","room","limit").contains(mode(data));
    }
    public FloatPcmAudioFilter build(JsonElement data,AudioDataFormat format,FloatPcmAudioFilter output){
        return isEnabled(data)?new Processor(mode(data),format.sampleRate,format.channelCount,output):output;
    }

    // One gain envelope for all channels keeps the stereo image stable.
    static final class Processor implements FloatPcmAudioFilter {
        final FloatPcmAudioFilter out;
        final float[][] delay;
        final double averaging,attack,release,target;
        final boolean level;
        double power,gain=1,limit=1;
        int cursor;
        Processor(String mode,int rate,int channels,FloatPcmAudioFilter out){
            this.out=out;
            averaging=1-Math.exp(-1.0/(rate*.25));
            attack=1-Math.exp(-1.0/(rate*.012));
            release=1-Math.exp(-1.0/(rate*.45));
            target=mode.equals("night")?.105:.16;
            level=mode.equals("balanced")||mode.equals("night");
            delay=mode.equals("room")?new float[channels*3][]:null;
            if(delay!=null)for(int j=0;j<delay.length;j++)
                delay[j]=new float[Math.max(1,rate*(new int[]{29,43,59}[j%3]+j/3)/1000)];
        }
        public void process(float[][] samples,int offset,int length)throws InterruptedException{
            for(int i=offset;i<offset+length;i++){
                double peak=0,sum=0;
                for(int c=0;c<samples.length;c++){
                    float x=samples[c][i];
                    if(!Float.isFinite(x))x=0;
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
                    peak=Math.max(peak,Math.abs(x));
                }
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
            gain=limit=1;power=cursor=0;
            if(delay!=null)for(float[] line:delay)Arrays.fill(line,0);
        }
        public void flush(){}
        public void close(){}
    }
}
