package dev.sounds;

import com.sedmelluq.discord.lavaplayer.track.playback.*;
import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

// Observe encoded frames without decoding them or changing buffer semantics.
final class Meter implements AudioFrameBuffer {
    static final class Stats {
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
            config.setFrameBufferFactory((duration,format,stop)->new Meter(this,factory.create(duration,format,stop)));
        }
        Map<String,Object> report(){
            var providersReport=new TreeMap<String,Object>();
            providers.forEach((k,v)->providersReport.put(k,v.report()));
            long elapsed=millis.sum();
            var result=new LinkedHashMap<String,Object>();
            result.put("frames",frames.sum());
            result.put("averageOutputKbps",elapsed==0?null:Math.round(800.0*bytes.sum()/elapsed)/100.0);
            result.put("providers",providersReport);
            return result;
        }
    }
    static final class Counter {
        final LongAdder started=new LongAdder(),latency=new LongAdder(),failures=new LongAdder();
        Map<String,Object> report(){
            long ok=started.sum(),bad=failures.sum();
            var data=new LinkedHashMap<String,Object>();
            data.put("producedFrames",ok);
            data.put("failedBeforeFrames",bad);
            data.put("firstFrameMs",ok==0?null:latency.sum()/ok);
            data.put("startSuccessPercent",ok+bad==0?null:Math.round(10000.0*ok/(ok+bad))/100.0);
            return data;
        }
    }
    private final AudioFrameBuffer delegate;
    private final Stats stats;
    private Counter pending;
    private long start;
    Meter(Stats stats,AudioFrameBuffer delegate){this.stats=stats;this.delegate=delegate;}
    void begin(String provider){
        pending=stats.providers.computeIfAbsent(provider,key->new Counter());
        start=System.nanoTime();
    }
    void finish(boolean failed){
        if(failed&&pending!=null)pending.failures.increment();
        pending=null;
    }
    public void consume(AudioFrame f)throws InterruptedException{
        boolean audio=!f.isTerminator();
        int bytes=audio?f.getDataLength():0;
        long ms=audio?f.getFormat().frameDuration():0;
        delegate.consume(f);
        if(bytes>0&&ms>0){
            stats.bytes.add(bytes);stats.millis.add(ms);stats.frames.increment();
            if(pending!=null){
                pending.latency.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start));
                pending.started.increment();pending=null;
            }
        }
    }
    public void rebuild(AudioFrameRebuilder rebuilder){delegate.rebuild(rebuilder);}
    public void clear(){delegate.clear();}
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
