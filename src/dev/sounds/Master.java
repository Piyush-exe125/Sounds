package dev.sounds;

import com.sedmelluq.discord.lavaplayer.filter.FloatPcmAudioFilter;
import kotlinx.serialization.json.*;
import java.util.*;
import java.util.concurrent.atomic.LongAdder;

/** Stereo-linked dynamics. Each player has its own state, including seek reset. */
final class Master implements FloatPcmAudioFilter {
    static final List<String> MODES=List.of("studiopro","concert","deepbass","crystalvocal","headphone","bollywood","punjabi","eq20");
    static final int[] HZ={31,44,63,88,125,177,250,354,500,707,1000,1414,2000,2828,4000,5657,8000,11314,14000,16000};
    static final class Metrics {
        volatile double ceiling=.86;
        final LongAdder frames=new LongAdder(),limited=new LongAdder(),over=new LongAdder();
        Map<String,Long> report(){return Map.of("processedSamplesPerChannel",frames.sum(),"inputOverFullScale",over.sum(),"limitedSamplesPerChannel",limited.sum());}
    }
    static double[] gains(JsonElement data){
        double[] result=new double[20];
        if(data instanceof JsonObject obj && obj.get("gains") instanceof JsonArray values){
            for(int i=0;i<Math.min(20,values.size());i++){
                if(values.get(i) instanceof JsonPrimitive p)try{
                    double db=Double.parseDouble(p.getContent());
                    if(Double.isFinite(db))result[i]=Math.max(-9,Math.min(9,db));
                }catch(NumberFormatException ignored){}
            }
        }
        return result;
    }
    static final class Biquad {
        final double b0,b1,b2,a1,a2;
        double z1,z2;
        Biquad(double b0,double b1,double b2,double a1,double a2){
            this.b0=b0;this.b1=b1;this.b2=b2;this.a1=a1;this.a2=a2;
        }
        double sample(double x){
            double y=b0*x+z1;
            z1=b1*x-a1*y+z2;
            z2=b2*x-a2*y;
            return y;
        }
        void reset(){z1=z2=0;}
        static Biquad band(int hz,double db){
            double a=Math.pow(10,db/40),w=2*Math.PI*hz/48000,alpha=Math.sin(w)/5.6;
            double scale=1/(1+alpha/a),b=-2*Math.cos(w)*scale;
            return new Biquad((1+alpha*a)*scale,b,(1-alpha*a)*scale,b,(1-alpha/a)*scale);
        }
    }
    static final class Channel {
        // 48 kHz K-weighting shelf and RLB high-pass.
        final Biquad shelf=new Biquad(1.53512485958697,-2.69169618940638,1.19839281085285,-1.69065929318241,.73248077421585);
        final Biquad hp=new Biquad(1,-2,1,-1.99004745483398,.99007225036621);
        final List<Biquad> eq=new ArrayList<>();
        final double[] bands=new double[3],history=new double[16];
        double bass,presence;
        void reset(){
            shelf.reset();hp.reset();eq.forEach(Biquad::reset);
            bass=presence=0;Arrays.fill(history,0);
        }
    }
    // Three intermediate phases of a 4x windowed-sinc peak detector.
    static final double[][] FIR=new double[3][16];
    static {
        for(int p=0;p<3;p++){
            double sum=0;
            for(int k=0;k<16;k++){
                double x=k-7-(p+1)*.25;
                double v=Math.sin(Math.PI*x)/(Math.PI*x)*(.5+.5*Math.cos(Math.PI*x/8));
                FIR[p][k]=v;sum+=v;
            }
            for(int k=0;k<16;k++)FIR[p][k]/=sum;
        }
    }
    final Channel[] ch;
    final FloatPcmAudioFilter out;
    final Metrics metrics;
    final double[] envelope=new double[3],gain=new double[3],peak=new double[3];
    final double width,bottom,voice,air;
    final boolean custom;
    final double[] blocks=new double[4];
    double energy,level=1,target=1,limiter=1,midPower,sidePower,lufs=-120;
    int count,block,head,tail;
    Master(String mode,int channels,FloatPcmAudioFilter output,double[] gains,Metrics metrics){
        out=output;this.metrics=metrics;ch=new Channel[channels];
        custom=mode.equals("eq20");
        width=switch(mode){case "concert"->1.22;case "headphone"->.87;default->1;};
        bottom=switch(mode){case "deepbass"->1.70;case "punjabi"->1.42;case "headphone"->1.09;default->1;};
        voice=switch(mode){case "crystalvocal"->1.26;case "bollywood"->1.17;case "punjabi"->1.06;default->1;};
        air=switch(mode){case "concert"->1.08;case "headphone"->.94;default->1;};
        for(int c=0;c<channels;c++){
            ch[c]=new Channel();
            if(custom)for(int i=0;i<HZ.length;i++)if(gains[i]!=0)ch[c].eq.add(Biquad.band(HZ[i],gains[i]));
        }
        Arrays.fill(gain,1);
    }
    void tick(){
        blocks[block%4]=energy/4800;block++;energy=0;count=0;
        if(block>=4){
            double sum=blocks[0]+blocks[1]+blocks[2]+blocks[3];
            lufs=-.691+10*Math.log10(Math.max(1e-12,sum*.25));
            target=lufs < -55 ? 1 : Math.max(.25,Math.min(1.6,Math.pow(10,(-16-lufs)/20)));
        }
    }
    public void process(float[][] data,int offset,int length)throws InterruptedException{
        int limited=0,over=0;
        double ceiling=metrics==null?.86:metrics.ceiling;
        for(int n=offset;n<offset+length;n++){
            Arrays.fill(peak,0);
            double inputPeak=0;
            for(int c=0;c<ch.length;c++){
                Channel s=ch[c];
                double x=Float.isFinite(data[c][n])?data[c][n]:0;
                inputPeak=Math.max(inputPeak,Math.abs(x));
                for(int j=0;j<s.eq.size();j++)x=s.eq.get(j).sample(x);
                s.bass+=.02073*(x-s.bass);
                s.presence+=.46651*(x-s.presence);
                s.bands[0]=s.bass;s.bands[1]=s.presence-s.bass;s.bands[2]=x-s.presence;
                for(int j=0;j<3;j++)peak[j]=Math.max(peak[j],Math.abs(s.bands[j]));
            }
            if(inputPeak>1)over++;
            if(!custom)for(int j=0;j<3;j++){
                double e=envelope[j];
                envelope[j]=e+(peak[j]-e)*(peak[j]>e?.008:.00025);
                double threshold=j==0?.40:j==1?.48:.23;
                double g=threshold/Math.max(threshold,envelope[j]);
                g=.45+.55*g;
                if(j==2&&envelope[2]>.055&&envelope[2]>envelope[1]*.65)g*=.77;
                gain[j]+=(g-gain[j])*(g<gain[j]?.01:.00021);
            }
            for(int c=0;c<ch.length;c++){
                var b=ch[c].bands;
                double boost=1+(bottom-1)/(1+3*envelope[0]);
                data[c][n]=(float)(b[0]*boost*gain[0]+b[1]*voice*gain[1]+b[2]*air*gain[2]);
            }
            if(ch.length==2&&width!=1){
                double mid=(data[0][n]+data[1][n])*.5,side=(data[0][n]-data[1][n])*.5;
                midPower+=.001*(mid*mid-midPower);sidePower+=.001*(side*side-sidePower);
                side*=sidePower>midPower*.72?Math.min(1,width):width;
                data[0][n]=(float)(mid+side);data[1][n]=(float)(mid-side);
            }
            if(!custom){
                for(int c=0;c<ch.length;c++){
                    double y=ch[c].hp.sample(ch[c].shelf.sample(data[c][n]));energy+=y*y;
                }
                if(++count==4800)tick();
                level+=(target-level)*(target<level?.00028:.000035);
            }
            double max=0;
            for(int c=0;c<ch.length;c++){
                double[] h=ch[c].history;
                h[head]=data[c][n]*level;
                max=Math.max(max,Math.abs(h[head]));
                for(int phase=0;phase<3;phase++){
                    double v=0;
                    for(int j=0;j<16;j++)v+=h[(head-j)&15]*FIR[phase][j];
                    max=Math.max(max,Math.abs(v));
                }
            }
            limiter=Math.min(limiter+.00012*(1-limiter),ceiling/Math.max(ceiling,max));
            if(limiter<.999)limited++;
            for(int c=0;c<ch.length;c++){
                double y=ch[c].history[(head-10)&15]*limiter;
                data[c][n]=(float)Math.max(-ceiling,Math.min(ceiling,y));
            }
            head=(head+1)&15;
        }
        if(metrics!=null){metrics.frames.add(length);metrics.limited.add(limited);metrics.over.add(over);}
        if(length>0)tail=10;
        out.process(data,offset,length);
    }
    public void seekPerformed(long requested,long actual){
        count=block=head=tail=0;energy=midPower=sidePower=0;level=target=limiter=1;lufs=-120;
        Arrays.fill(blocks,0);Arrays.fill(envelope,0);Arrays.fill(gain,1);
        for(Channel c:ch)c.reset();
    }
    public void flush()throws InterruptedException{
        if(tail>0){process(new float[ch.length][tail],0,tail);tail=0;}
    }
    public void close(){}
}
