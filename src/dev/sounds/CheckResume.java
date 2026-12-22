package dev.sounds;

import java.io.IOException;
import java.util.concurrent.*;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.track.*;
import com.sedmelluq.discord.lavaplayer.track.playback.*;

final class CheckResume {
    static void frame(LocalAudioTrackExecutor e,long ms)throws InterruptedException{
        var format=com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats.DISCORD_OPUS;
        e.getAudioBuffer().consume(new ImmutableAudioFrame(ms,format.silenceBytes(),100,format));
    }
    static void test()throws Exception{
        var want=new AudioTrackInfo("Gani (Official Video) | Akhil Feat Manni Sandhu | Speed Records",
            "Speed Records",277000,"yt",false,null);
        var match=new AudioTrackInfo("Gani","Manni Sandhu, Akhil",267000,"gn",false,null);
        var wrong=new AudioTrackInfo("Gani","Someone Else",267000,"wrong",false,null);
        if(!Backup.credited(want.title).equals("Akhil")||
            Backup.rank(Backup.title(want.title),want.author,want,match,false)<60||
            Backup.rank(Backup.title(want.title),want.author,want,wrong,false)>=60)throw new AssertionError("artist credits");
        var wavy=new AudioTrackInfo("Wavy","Karan Aujla",180000,"sc",false,null);
        var unrelated=new AudioTrackInfo("Wavy","Other Singer",180000,"sc2",false,null);
        for(String label:java.util.List.of("WAVY (Official Video) | Karan Aujla","Karan Aujla - Wavy","Wavy - Karan Aujla")){
            var video=new AudioTrackInfo(label,"Label",182000,"yt",false,null);
            if(Backup.rank(Backup.title(label),video.author,video,wavy,false)<60||
               Backup.rank(Backup.title(label),video.author,video,unrelated,false)>=60)throw new AssertionError(label);
        }
        var m=new DefaultAudioPlayerManager();
        var core=new Sounds();
        try{
            new Bind(core).configure(m);
            m.registerSourceManager(core);
            var ready=new CountDownLatch(1);
            var primary=new CheckPlayback.Song(new CheckPlayback.Fake("youtube")){
                public void process(LocalAudioTrackExecutor e)throws Exception{
                    frame(e,42000);
                    if(!ready.await(4,TimeUnit.SECONDS))throw new AssertionError("first frame");
                    throw new java.io.EOFException("MPEG decode error");
                }
                protected AudioTrack makeShallowClone(){return new CheckPlayback.Song(src){
                    public void process(LocalAudioTrackExecutor e)throws Exception{return; /* empty reopened stream */}
                };} 
            };
            var retryReady=new CountDownLatch(1);
            var broken=new CheckPlayback.Song(new CheckPlayback.Fake("youtube")){
                public void process(LocalAudioTrackExecutor e)throws Exception{
                    frame(e,42000);
                    if(!retryReady.await(4,TimeUnit.SECONDS))throw new AssertionError("retry frame");
                    throw new IOException("TVHTML5: Something went wrong when decoding the track. WEB: This video requires login.");
                }
                protected AudioTrack makeShallowClone(){
                    return new CheckPlayback.Song(src){
                        public void process(LocalAudioTrackExecutor e)throws Exception{
                            long[] seek={-1};
                            e.executeProcessingLoop(()->frame(e,seek[0]+20),pos->seek[0]=pos,false);
                        }
                    };
                }
            };
            var retryPlayer=m.createPlayer();
            retryPlayer.playTrack(new Recovery(core,broken));
            var before=retryPlayer.provide(4,TimeUnit.SECONDS);
            retryReady.countDown();
            var after=retryPlayer.provide(5,TimeUnit.SECONDS);
            if(before==null||after==null||after.getTimecode()!=42020||core.retries.sum()!=1)
                throw new AssertionError("same video resume");
            retryPlayer.destroy();
            if(Recovery.interruptedStream(new IOException("This video requires login.")))throw new AssertionError();
            System.out.println("YouTube mixed decode/login error resumed same ID at 42020ms");
            var alternate=new CheckPlayback.Fake("gaana"){
                public AudioItem loadItem(com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager a,AudioReference r){
                    return new CheckPlayback.Song(this){
                        public void process(LocalAudioTrackExecutor e)throws Exception{
                            long[] seek={-1};
                            e.executeProcessingLoop(()->frame(e,seek[0]+20),pos->seek[0]=pos,false);
                        }
                    };
                }
            };
            m.registerSourceManager(alternate);
            var player=m.createPlayer();
            player.playTrack(new Recovery(core,primary,primary.getInfo()));
            var first=player.provide(4,TimeUnit.SECONDS);
            ready.countDown();
            var next=player.provide(5,TimeUnit.SECONDS);
            if(first==null||first.getTimecode()!=42000||next==null||next.getTimecode()!=42020)
                throw new AssertionError("resume timestamp "+(next==null?"missing":next.getTimecode()));
            player.destroy();
            if(core.stability.emptyAttempts.sum()!=1||core.retries.sum()!=3)throw new AssertionError("one reopen then alternate");
            if(!Recovery.login(new IOException("Sign in to confirm you’re not a bot")))throw new AssertionError();
            if(!Backup.title("Dhun (Official Video) | Film").equals("Dhun"))throw new AssertionError();
            System.out.println("MPEG failure after 42000ms recovered at 42020ms");
        }finally{m.shutdown();}
    }
}
