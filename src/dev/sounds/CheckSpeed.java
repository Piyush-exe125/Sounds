package dev.sounds;
import com.sedmelluq.discord.lavaplayer.player.*;
import com.sedmelluq.discord.lavaplayer.track.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public class CheckSpeed {
    static class Delayed extends CheckPlayback.Fake {
        final int delay;
        final AtomicInteger calls=new AtomicInteger();
        Delayed(String name,int delay){super(name);this.delay=delay;}
        public AudioItem loadItem(AudioPlayerManager m,AudioReference ref){
            calls.incrementAndGet();
            try{Thread.sleep(ref.identifier.contains("repeat")?150:delay);}catch(InterruptedException e){Thread.currentThread().interrupt();return null;}
            return name.equals("youtube")&&ref.identifier.contains("slow")?null:
                new BasicAudioPlaylist("results",List.of(new CheckPlayback.Song(this)),null,true);
        }
    }
    public static void main(String[] args)throws Exception{
        var m=new DefaultAudioPlayerManager();
        var core=new Sounds();
        var youtube=new Delayed("youtube",1600);
        var gaana=new Delayed("gaana",80);
        try{
            new Bind(core).configure(m);
            m.registerSourceManager(core);
            m.registerSourceManager(youtube);
            m.registerSourceManager(gaana);
            for(String q:List.of("slow","repeat","repeat")){
                long t=System.nanoTime();
                var result=core.loadItem(m,new AudioReference("ytmsearch:"+q,null));
                if(q.equals("slow")){if(result!=AudioReference.NO_TRACK||gaana.calls.get()!=0)throw new AssertionError("YT search leaked");continue;}
                var list=(AudioPlaylist)result;
                var track=(Recovery)list.getTracks().get(0);
                System.out.println(q+" "+track.primary.getSourceManager().getSourceName()+" "+(System.nanoTime()-t)/1000000+"ms");
            }
            System.out.println("Calls YT="+youtube.calls+" Gaana="+gaana.calls);
        }finally{m.shutdown();}
        m=new DefaultAudioPlayerManager();
        core=new Sounds();
        try{
            new Bind(core).configure(m);
            m.registerSourceManager(core);
            m.registerSourceManager(youtube);
            m.registerSourceManager(new Delayed("gaana",1400));
            m.registerSourceManager(new Delayed("soundcloud",90));
            var player=m.createPlayer();
            var song=new CheckPlayback.Song(youtube);
            var track=new Recovery(core,song,song.getInfo());
            long start=System.nanoTime();
            player.playTrack(track);
            var frame=player.provide(5,java.util.concurrent.TimeUnit.SECONDS);
            if(frame==null||frame.getTimecode()!=20||core.retries.sum()!=1)throw new AssertionError();
            System.out.println("Login failure to first Opus frame: "+(System.nanoTime()-start)/1000000+"ms");
            player.destroy();
        }finally{m.shutdown();}
    }
}
