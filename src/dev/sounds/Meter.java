package dev.sounds;

import com.sedmelluq.discord.lavaplayer.track.playback.*;
import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

// Observe encoded frames without decoding them or changing buffer semantics.
final class Meter implements AudioFrameBuffer {
    static final class Stats {
        volatile boolean adaptive;
        final java.util.concurrent.atomic.AtomicLong until=new java.util.concurrent.atomic.AtomicLong();
        final LongAdder stalls=new LongAdder();
        int bufferDuration(int duration){
            if(!adaptive||duration<=0||duration>=15000||until.get()<=System.currentTimeMillis())return duration;
            return Math.min(15000,duration+Math.min(2000,duration/2));
        }
        void delayed(){
            stalls.increment();
            until.set(System.currentTimeMillis()+60000);
        }
        final LongAdder bytes=new LongAdder(),millis=new LongAdder(),frames=new LongAdder();
        final Map<String,Counter> providers=new ConcurrentHashMap<>();
        int penalty(String engine){
            var c=providers.get(engine);
            if(c==null)return 0;
            long ok=c.started.sum(),bad=c.failures.sum();
            if(ok+bad<5)return 0;
            return (int)(12*bad/(ok+bad))+(ok>0&&c.latency.sum()/ok>3000?3:0);
        }
        void install(AudioConfiguration config){
            var factory=config.getFrameBufferFactory();
            config.setFrameBufferFactory((duration,format,stop)->new Meter(this,factory.create(bufferDuration(duration),format,stop)));
        }
        Map<String,Object> report(){
            var providersReport=new TreeMap<String,Object>();
            providers.forEach((k,v)->providersReport.put(k,v.report()));
            long elapsed=millis.sum();
            var result=new LinkedHashMap<String,Object>();
            result.put("adaptiveBuffer",adaptive);
            result.put("lowBufferGaps",stalls.sum());
            result.put("extraBufferWindowMs",adaptive?Math.max(0,until.get()-System.currentTimeMillis()):0);
            result.put("frames",frames.sum());
            result.put("averageOutputKbps",elapsed==0?null:Math.round(800.0*bytes.sum()/elapsed)/100.0);
            result.put("providers",providersReport);
            return result;
        }
    }
    static final class Counter {
        private final long[] samples=new long[128];
        private int cursor,count;
        synchronized void addLatency(long ms){
            samples[cursor]=ms;
            cursor=(cursor+1)%samples.length;
            count=Math.min(count+1,samples.length);
            latency.add(ms);
            started.increment();
        }
        synchronized Map<String,Long> recent(){
            long[] sorted=Arrays.copyOf(samples,count);
            Arrays.sort(sorted);
            if(count==0)return Map.of("samples",0L);
            return Map.of("samples",(long)count,"p50Ms",sorted[(count-1)/2],
                "p95Ms",sorted[(95*count-1)/100],"maxMs",sorted[count-1]);
        }
        final LongAdder active=new LongAdder(),started=new LongAdder(),latency=new LongAdder(),failures=new LongAdder();
        Map<String,Object> report(){
            long ok=started.sum(),bad=failures.sum();
            var data=new LinkedHashMap<String,Object>();
            data.put("recentFirstFrame",recent());
            data.put("activeAttempts",active.sum());
            data.put("producedFrames",ok);
            data.put("failedBeforeFrames",bad);
            data.put("firstFrameMs",ok==0?null:latency.sum()/ok);
            data.put("startSuccessPercent",ok+bad==0?null:Math.round(10000.0*ok/(ok+bad))/100.0);
            return data;
        }
    }
    private final AudioFrameBuffer delegate;
    private final Stats stats;
    private Counter pending,current;
    Runnable onFirstFrame;
    private long start,lastNanos,lastMs;
    Meter(Stats stats,AudioFrameBuffer delegate){this.stats=stats;this.delegate=delegate;}
    void begin(String provider){
        pending=stats.providers.computeIfAbsent(provider,key->new Counter());
        current=pending;current.active.increment();
        lastNanos=0;start=System.nanoTime();
    }
    boolean waitingForFrame(){return pending!=null;}
    void finish(boolean failed){
        if(current!=null){current.active.decrement();current=null;}
        if(failed&&pending!=null)pending.failures.increment();
        pending=null;onFirstFrame=null;
    }
    public void consume(AudioFrame f)throws InterruptedException{
        boolean audio=!f.isTerminator();
        int bytes=audio?f.getDataLength():0;
        long ms=audio?f.getFormat().frameDuration():0;
        if(audio&&stats.adaptive){
            long now=System.nanoTime(),delta=now-lastNanos;
            if(lastNanos!=0&&delta>250_000_000L&&delta<5_000_000_000L&&
               f.getTimecode()-lastMs==ms&&delegate.getFullCapacity()-delegate.getRemainingCapacity()<5)
                stats.delayed();
            lastMs=f.getTimecode();
        }
        delegate.consume(f);
        if(audio&&stats.adaptive)lastNanos=System.nanoTime();
        if(bytes>0&&ms>0){
            stats.bytes.add(bytes);stats.millis.add(ms);stats.frames.increment();
            if(pending!=null){
                pending.addLatency(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start));
                pending=null;
                if(onFirstFrame!=null){onFirstFrame.run();onFirstFrame=null;}
            }
        }
    }
    public void rebuild(AudioFrameRebuilder rebuilder){delegate.rebuild(rebuilder);}
    public void clear(){lastNanos=0;delegate.clear();}
    public int getRemainingCapacity(){return delegate.getRemainingCapacity();}
    public int getFullCapacity(){return delegate.getFullCapacity();}
    public void waitForTermination()throws InterruptedException{delegate.waitForTermination();}
    public void setTerminateOnEmpty(){delegate.setTerminateOnEmpty();}
    public void setClearOnInsert(){delegate.setClearOnInsert();}
    public boolean hasClearOnInsert(){return delegate.hasClearOnInsert();}
    public void lockBuffer(){delegate.lockBuffer();}
    public boolean hasReceivedFrames(){return delegate.hasReceivedFrames();}
    public Long getLastInputTimecode(){return delegate.getLastInputTimecode();}
    public boolean provide(MutableAudioFrame f,long t,TimeUnit u)throws InterruptedException,TimeoutException{return delegate.provide(f,t,u);}
    public boolean provide(MutableAudioFrame f){return delegate.provide(f);}
    public AudioFrame provide(long t,TimeUnit u)throws InterruptedException,TimeoutException{return delegate.provide(t,u);}
    public AudioFrame provide(){return delegate.provide();}
}
