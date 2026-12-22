package dev.sounds;

import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.track.*;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.clients.*;
import dev.lavalink.youtube.track.YoutubeAudioTrack;
import java.util.*;
import java.util.concurrent.*;

public final class YouTubeProbe {
    static final String base="https://www.youtube.com/watch?v=";
    static int failures;
    static void result(String label,boolean ok,String detail){
        if(!ok)failures++;
        System.out.println("PROBE "+label+" "+(ok?"PASS":"FAIL")+" "+detail);
    }
    static String reason(Throwable e){
        if(e==null)return "timeout-or-empty";
        String reason=e.getClass().getSimpleName();
        for(int i=0;e!=null&&i<12;i++,e=e.getCause()){
            String s=String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
            var issues=new ArrayList<String>();
            if(s.contains("requires login")||s.contains("sign in"))issues.add("login-required");
            if(s.contains("no usable audio formats"))issues.add("no-formats");
            if(s.contains("must find sig")||s.contains("cipher"))issues.add("player-script");
            if(s.contains("video is unavailable"))issues.add("unavailable");
            if(!issues.isEmpty())return String.join(",",issues);
            if(s.contains("unknownhost"))return "dns";
            if(s.contains("403"))return "http-403";
            if(s.contains("429"))return "rate-limit";
            if(s.contains("502"))return "http-502";
            reason=e.getClass().getSimpleName();
        }
        return reason;
    }
    static void play(DefaultAudioPlayerManager m,Sounds core,YoutubeAudioSourceManager source,String id)throws Exception{
        var p=m.createPlayer();
        var error=new java.util.concurrent.atomic.AtomicReference<Throwable>();
        p.addListener(new AudioEventAdapter(){
            public void onTrackException(AudioPlayer player,AudioTrack track,FriendlyException e){error.set(e);}
        });
        // Force actual client format loading even if the separate metadata request failed.
        var info=new AudioTrackInfo("Playback probe","probe",0,id,false,base+id);
        var track=new Recovery(core,new YoutubeAudioTrack(info,source));
        int frames=0,nonSilent=0;
        long start=System.nanoTime(),first=-1,last=-1;
        try{
            p.playTrack(track);
            while(frames<500&&System.nanoTime()-start<TimeUnit.SECONDS.toNanos(45)){
                if(error.get()!=null)break;
                var f=p.provide(1,TimeUnit.SECONDS);
                if(f==null)continue;
                if(f.isTerminator()||f.getTimecode()<last||f.getDataLength()==0)break;
                last=f.getTimecode();
                if(first<0)first=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
                if(!Arrays.equals(f.getData(),f.getFormat().silenceBytes()))nonSilent++;
                frames++;
            }
        }finally{p.destroy();}
        result("stream-"+id,frames==500&&nonSilent>0&&error.get()==null,
            "frames="+frames+" nonSilent="+nonSilent+" firstMs="+first+" endMs="+last+
            (frames==500?"":" reason="+reason(error.get())));
    }
    public static void main(String[] args)throws Exception{
        var m=new DefaultAudioPlayerManager();
        var core=new Sounds();
        core.autoRecovery=false;
        var yt=new YoutubeAudioSourceManager(new Music(),new Web(),new MWeb(),new WebEmbedded(),new AndroidVr());
        if(System.getProperty("https.proxyHost")!=null)
            yt.getHttpInterfaceManager().configureBuilder(b->b.useSystemProperties());
        new Bind(core).configure(m);
        m.registerSourceManager(yt);
        try{
            var queries=new LinkedHashMap<String,String>();
            queries.put("YT","ytsearch:Anuv Jain Husn");
            queries.put("YTM","ytmsearch:Anuv Jain Husn");
            queries.put("direct",base+"sqfHiNiRmug");
            queries.put("mix",base+"YALvuUpY_b0&list=RDYALvuUpY_b0");
            yt.setPlaylistPageCount(1);
            for(var entry:queries.entrySet()){
                try{
                    var item=yt.loadItem(m,new AudioReference(entry.getValue(),null));
                    var hits=Sounds.tracks(item);
                    boolean valid=!hits.isEmpty()&&hits.stream().allMatch(t->t.getSourceManager()==yt);
                    if(entry.getKey().equals("mix"))valid&=item instanceof AudioPlaylist pl&&!pl.isSearchResult();
                    if(entry.getKey().equals("direct"))valid&=hits.size()==1&&hits.get(0).getIdentifier().equals("sqfHiNiRmug");
                    result(entry.getKey(),valid,"count="+hits.size());
                }catch(Exception e){result(entry.getKey(),false,reason(e));}
            }
            core.autoRecovery=true;
            try{
                var resolved=core.loadItem(m,new AudioReference(queries.get("direct"),null));
                var raw=resolved instanceof Recovery r?r.primary:resolved;
                boolean exact=raw instanceof AudioTrack t&&t.getSourceManager()==yt&&"sqfHiNiRmug".equals(t.getIdentifier());
                result("direct-sounds",exact,"metadataOnly=true mirror="+(resolved instanceof Mirror));
            }catch(Exception e){result("direct-sounds",false,reason(e));}
            finally{core.autoRecovery=false;}
            for(String id:List.of("sqfHiNiRmug","C3EpiN1GpCc","YALvuUpY_b0")){
                try{play(m,core,yt,id);}catch(Exception e){result("stream-"+id,false,reason(e));}
            }
            System.out.println("PROBE engine "+core.engine.report());
        }finally{m.shutdown();core.shutdown();}
        if(failures>0)System.exit(1);
    }
}
