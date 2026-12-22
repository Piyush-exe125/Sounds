package dev.sounds;

import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import com.sedmelluq.discord.lavaplayer.track.InternalAudioTrack;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.cipher.CipherManager;
import dev.lavalink.youtube.clients.skeleton.Client;
import dev.lavalink.youtube.track.YoutubeAudioTrack;
import dev.lavalink.youtube.track.format.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

/** Separate playback view. Never reorder or mutate the upstream manager's shared clients. */
final class Engine {
    boolean enabled=true, adaptive=true, preferOpus=true, validate=true;
    int cooldownSeconds=45;
    private final Map<String,Health> stats=new ConcurrentHashMap<>();
    private final Map<YoutubeAudioSourceManager,View> views=new IdentityHashMap<>();
    private final LongAdder routed=new LongAdder(),opus=new LongAdder(),fallback=new LongAdder();
    private volatile boolean incompatible;
    // youtube-source attempts clients serially on the playback worker. A format
    // response alone is not a successful start. Track the pending client until PCM/Opus arrives.
    private final ThreadLocal<Attempt> playing=new ThreadLocal<>();
    final class Attempt {
        Health pending;
        void next(){
            if(pending!=null)pending.outcome(false,cooldownSeconds);
            pending=null;
        }
        void firstFrame(){
            if(pending!=null)pending.outcome(true,cooldownSeconds);
            pending=null;
        }
    }
    void begin(){playing.set(new Attempt());}
    void firstFrame(){var a=playing.get();if(a!=null)a.firstFrame();}
    void finish(boolean failed){
        var a=playing.get();
        playing.remove();
        if(a!=null&&failed)a.next();
    }

    static final class Health {
        long successes,failures,until,latency;
        int streak;
        long starts,afterFormatErrors,lastStart;
        synchronized void outcome(boolean started,int seconds){
            if(started){starts++;lastStart=System.currentTimeMillis();streak=0;until=0;}
            else{afterFormatErrors++;penalize(System.currentTimeMillis(),seconds);}
        }
        private void penalize(long now,int seconds){
            if(++streak>=2){until=now+seconds*1000L;streak=0;}
        }
        synchronized void record(boolean ok,long ms,long now,int seconds){
            if(ok){
                successes++;
                latency=successes==1?ms:(3*latency+ms)/4;
            }else{
                failures++;
                penalize(now,seconds);
            }
        }
        synchronized int cost(long now){
            // Prefer a client with recent audio over one that only returned formats.
            int proven=lastStart>0&&now>=lastStart&&now-lastStart<120000&&streak==0&&until<=now?1100:0;
            return -proven+(until>now?10000:0)+streak*1500+(successes<3?0:(int)Math.min(10,latency/100)*100);
        }
        synchronized Map<String,Long> snapshot(){
            return Map.of("audioStarts",starts,"failedAfterFormat",afterFormatErrors,"formatsReady",successes,"formatErrors",failures,"latencyMs",latency,
                "deprioritizedMs",Math.max(0,until-System.currentTimeMillis()));
        }
    }
    Health health(Client c){return stats.computeIfAbsent(c.getIdentifier(),k->new Health());}
    Client[] ordered(Client[] input){
        Client[] clients=input.clone();
        if(adaptive){
            long now=System.currentTimeMillis();
            Map<String,Integer> costs=new HashMap<>();
            for(Client c:clients)costs.put(c.getIdentifier(),health(c).cost(now));
            Arrays.sort(clients,Comparator.comparingInt(c->costs.get(c.getIdentifier())));
        }
        return clients;
    }
    static boolean valid(StreamFormat f){
        if(f==null||f.getContentLength()==0)return false;
        try{
            var uri=f.getUrl();
            return uri!=null&&uri.getHost()!=null&&"https".equalsIgnoreCase(uri.getScheme());
        }catch(RuntimeException invalid){return false;}
    }
    StreamFormat choose(TrackFormats formats){
        StreamFormat original;
        try{original=formats.getBestFormat();}
        catch(RuntimeException e){if(!validate)throw e;original=null;}
        if(preferOpus){
            StreamFormat best=null;
            for(var f:formats.getFormats()){
                if(!valid(f)||f.getInfo()!=FormatInfo.WEBM_OPUS||!f.isDefaultAudioTrack()||
                    f.isDrc()||f.getAudioChannels()!=2||f.getContentLength()<1||f.getBitrate()<=0)continue;
                if(best==null||f.getBitrate()>best.getBitrate())best=f;
            }
            if(best!=null&&valid(original)&&original.getAudioChannels()==2&&!original.isDrc()&&original.isDefaultAudioTrack()&&best.getBitrate()<96000&&original.getBitrate()>best.getBitrate()*2)return original;
            if(best!=null){opus.increment();return best;}
        }
        if(!validate||valid(original))return original;
        var usable=formats.getFormats().stream().filter(Engine::valid).toList();
        if(usable.isEmpty())throw new IllegalStateException("No usable audio formats");
        return new TrackFormats(usable,formats.getPlayerScriptUrl()).getBestFormat();
    }
    Client observe(Client c,YoutubeAudioSourceManager owner){
        return (Client)Proxy.newProxyInstance(Client.class.getClassLoader(),new Class<?>[]{Client.class},(proxy,method,args)->{
            if(!method.getName().equals("loadFormats")){
                try{return method.invoke(c,args);}catch(InvocationTargetException ex){throw ex.getCause();}
            }
            var attempt=playing.get();
            if(attempt!=null)attempt.next();
            long start=System.nanoTime();
            try{
                var list=c.loadFormats(owner,(HttpInterface)args[1],(String)args[2]);
                StreamFormat selected=choose(list);
                if(selected==null)throw new IllegalStateException("Missing audio format");
                health(c).record(true,TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start),System.currentTimeMillis(),cooldownSeconds);
                if(attempt!=null)attempt.pending=health(c);
                return new TrackFormats(list.getFormats(),list.getPlayerScriptUrl()){
                    public StreamFormat getBestFormat(){return selected;}
                };
            }catch(Exception e){
                if(!Recovery.cancelled(e))health(c).record(false,0,System.currentTimeMillis(),cooldownSeconds);
                throw e;
            }
        });
    }
    private final class View extends YoutubeAudioSourceManager {
        final YoutubeAudioSourceManager parent;
        View(YoutubeAudioSourceManager parent){
            super(parent.getClients().clone());
            this.parent=parent;
        }
        public Client[] getClients(){
            var result=ordered(parent.getClients());
            for(int i=0;i<result.length;i++)result[i]=observe(result[i],parent);
            return result;
        }
        public HttpInterface getInterface(){return parent.getInterface();}
        public CipherManager getCipherManager(){return parent.getCipherManager();}
    }
    synchronized InternalAudioTrack route(InternalAudioTrack original){
        if(!enabled||incompatible||original.getInfo().isStream||!(original instanceof YoutubeAudioTrack)||
           !(original.getSourceManager() instanceof YoutubeAudioSourceManager manager))return original;
        try{
            var view=views.computeIfAbsent(manager,View::new);
            var result=new YoutubeAudioTrack(original.getInfo(),view);
            result.setUserData(original.getUserData());
            routed.increment();
            return result;
        }catch(RuntimeException|LinkageError ex){
            incompatible=true;fallback.increment();
            Mirror.log.warn("Sounds using upstream YouTube playback after engine setup failed ({})",ex.getClass().getSimpleName());
            return original;
        }
    }
    synchronized void close(){views.values().forEach(View::shutdown);views.clear();}
    Map<String,Object> report(){
        Map<String,Object> clients=new TreeMap<>();
        stats.forEach((k,v)->clients.put(k,v.snapshot()));
        return Map.of("enabled",enabled,"adaptivePriority",adaptive,"preferOpus",preferOpus,
            "formatValidation",validate,"upstreamOnly",!enabled||incompatible,"clients",clients,
            "routed",routed.sum(),"opusSelected",opus.sum(),"setupFailures",fallback.sum());
    }
}
