package dev.sounds;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.*;

/** Invalid player filters must fail fast and must never count against a provider. */
final class CheckFilter {
    static void require(boolean value){if(!value)throw new AssertionError("filter");}
    static Exception filterBroken(){
        var bad=new IllegalArgumentException("Frequency <= 0");
        bad.setStackTrace(new StackTraceElement[]{
            new StackTraceElement("com.github.natanbc.lavadsp.tremolo.TremoloPcmAudioFilter","setFrequency","TremoloPcmAudioFilter.java",60),
            new StackTraceElement("lavalink.server.player.filters.TremoloConfig","build","filterConfigs.kt",84),
            new StackTraceElement("lavalink.server.player.filters.FilterChain","buildChain","FilterChain.kt",107),
            new StackTraceElement("com.sedmelluq.discord.lavaplayer.filter.UserProvidedAudioFilters","<init>","UserProvidedAudioFilters.java",28)});
        var all=new IOException("All clients failed to load the item. Client [WEB] failed: This video requires login.");
        var decode=new IOException("Client [TVHTML5] failed: Something went wrong when decoding the track.",bad);
        all.addSuppressed(decode);
        return all;
    }
    static void test()throws Exception{
        var broken=filterBroken();
        require(Recovery.filterFailure(broken));
        require(!Recovery.interruptedStream(broken));
        require(!Recovery.filterFailure(new EOFException()));
        require(!Recovery.filterFailure(new IOException("Client [WEB] failed: This video requires login.")));
        var friendly=Recovery.filterError(broken);
        require(friendly.getMessage().contains("tremolo")&&friendly.getMessage().contains("Frequency <= 0"));

        var core=new Sounds();
        try{
            var src=new CheckPlayback.Fake("youtube");
            var run=new Recovery(core,new CheckPlayback.Song(src));
            var plays=new AtomicInteger();
            try{
                run.run(new Recovery.Attempt(){
                    public boolean started(){return false;}
                    public void play(InternalAudioTrack t)throws Exception{plays.incrementAndGet();throw broken;}
                });
                throw new AssertionError();
            }catch(FriendlyException expected){
                require(plays.get()==1);
                require(core.stability.filterErrors.sum()==1);
                require(!core.cooling("youtube")&&core.health().get("playbackErrors").equals(0L));
            }

            // Login errors on one video only block that video. Several different videos mean an IP block.
            core.failed("youtube",true,"a");
            core.failed("youtube",true,"b");
            require(!core.cooling("youtube")&&core.youtubeIpFlags.sum()==0);
            core.failed("youtube",true,"c");
            require(core.cooling("youtube")&&core.youtubeIpFlags.sum()==1);
            core.success("youtube","a");
            require(!core.cooling("youtube"));
        }finally{core.shutdown();}
        // Every provider cooling must not empty a plain text search.
        var cold=new Sounds();
        try{
            AudioTrack song=(AudioTrack)java.lang.reflect.Proxy.newProxyInstance(CheckFilter.class.getClassLoader(),new Class[]{AudioTrack.class},
                (obj,method,params)->switch(method.getName()){
                    case "getInfo" -> new AudioTrackInfo("Kesariya","Arijit",241000L,"id",false,"https://example.org");
                    case "getDuration" -> 241000L;
                    case "makeClone" -> obj;
                    default -> null;
                });
            AudioSourceManager yt=(AudioSourceManager)java.lang.reflect.Proxy.newProxyInstance(CheckFilter.class.getClassLoader(),new Class[]{AudioSourceManager.class},
                (obj,method,params)->method.getName().equals("getSourceName")?"youtube":song);
            AudioPlayerManager mgr=(AudioPlayerManager)java.lang.reflect.Proxy.newProxyInstance(CheckFilter.class.getClassLoader(),new Class[]{AudioPlayerManager.class},
                (obj,method,params)->List.of(cold,yt));
            long future=System.currentTimeMillis()+60000;
            for(String engine:new String[]{"youtube","gaana","soundcloud"})cold.until.put(engine,future);
            require(cold.providers.stream().allMatch(p->cold.cooling(Sounds.engines.getOrDefault(p,p))));
            require(cold.loadItem(mgr,new AudioReference("sounds:Kesariya Arijit|240",null))!=AudioReference.NO_TRACK);
        }finally{cold.shutdown();}
        System.out.println("Invalid filter fast-fail and YouTube IP-block detection passed");
    }
}
