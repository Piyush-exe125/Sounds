package dev.sounds;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import com.sedmelluq.discord.lavaplayer.track.*;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;

final class CheckStability {
    static void require(boolean value){if(!value)throw new AssertionError("stability");}
    static void test()throws Exception{
        var core=new Sounds();
        var m=new DefaultAudioPlayerManager();
        var pool=Executors.newFixedThreadPool(16);
        try{
            var st=core.stability;
            st.note(new IOException("Client [TVHTML5] failed: Something went wrong when decoding the track. Client [WEB] failed: This video requires login."));
            require(st.report().toString().contains("TVHTML5=1")&&st.report().toString().contains("WEB=1"));
            require(Stability.variant("Dhun","Dhun (acoustic)")&&!Stability.variant("Dhun","Dhun (audio)"));
            var src=new CheckPlayback.Fake("youtube");
            var calls=new AtomicInteger();
            List<Future<AudioItem>> requests=new ArrayList<>();
            for(int i=0;i<256;i++){
                int id=i%8;
                requests.add(pool.submit(()->core.fast.cached("ytsearch:"+id,()->{
                    calls.incrementAndGet();
                    return new CheckPlayback.Song(src);
                })));
            }
            for(var f:requests)require(f.get(5,TimeUnit.SECONDS)!=null);
            require(calls.get()==8);
            core.fast.cached("scsearch:x",()->new CheckPlayback.Song(src));
            core.fast.invalidate("youtube");require(core.fast.size()==1);
            st.maxParallel=1;
            st.lookup("youtube",()->{
                require(st.lookup("youtube",()->new CheckPlayback.Song(src))==null);
                require(st.lookup("gaana",()->new CheckPlayback.Song(src))!=null);
                return null;
            });
            require(st.rejected.sum()==1);
            var counter=new Meter.Counter();
            for(int j=1;j<=256;j++)counter.addLatency(j);
            var recent=counter.recent();
            require(recent.get("samples")==128&&recent.get("p50Ms")==192&&recent.get("p95Ms")==250);
            require(FastLookup.pressured(.91,.2,0)&&FastLookup.pressured(.1,.95,0)&&FastLookup.pressured(-1,.1,16));
            require(!FastLookup.pressured(-1,.3,0));
            core.fast.overloadProtection=false;
            var ran=new CountDownLatch(1);
            core.fast.warm(()->true,ran::countDown);
            require(ran.await(3,TimeUnit.SECONDS));
            new Bind(core).configure(m);
            var retry=new Recovery(core,new CheckPlayback.Song(src));
            st.retries=0;
            AtomicInteger n=new AtomicInteger();
            retry.run(new Recovery.Attempt(){
                public boolean started(){return false;}
                public void play(InternalAudioTrack t)throws Exception{if(n.incrementAndGet()==1)throw new EOFException();}
            });
            require(n.get()==2);
            var calls503=new AtomicInteger();
            retry.run(new Recovery.Attempt(){
                public boolean started(){return false;}
                public void play(InternalAudioTrack t)throws Exception{
                    if(calls503.incrementAndGet()==1)throw new IOException("HTTP 503");
                }
            });
            require(calls503.get()==2&&!Recovery.interruptedStream(new IOException("HTTP 429")));
            var mixed=new Stability();mixed.note(new IOException("This video requires login. EOFException. Must find sig function. No supported audio streams available. Video unavailable"));
            for(String key:List.of("stream","login","cipher","format","unavailable"))
                require(mixed.report().get("youtubeFailureTypes").toString().contains(key+"=1"));
            mixed.note(new IOException("Network is unreachable. UnknownHostException. Read timed out"));
            for(String key:List.of("network","timeout","dns"))
                require(mixed.report().get("youtubeFailureTypes").toString().contains(key+"=1"));
            require(core.fast.first(List.of("weak","strong"),5,
                key->key.equals("weak")?80:120,x->x,200,1000,160)==120);
            require(core.fast.first(List.of("only"),5,key->90,x->x,200,1000,160)==90);
            st.refresh=false;
            try{
                retry.run(new Recovery.Attempt(){
                    public boolean started(){return false;}
                    public void play(InternalAudioTrack t)throws Exception{n.incrementAndGet();throw new EOFException();}
                });
                throw new AssertionError();
            }catch(EOFException expected){require(n.get()==3);}
            System.out.println("256 lookups / 8 loads, cache isolation, bounded refresh, delayed warmup and provider limits passed");
        }finally{pool.shutdownNow();core.shutdown();m.shutdown();}
    }
}
