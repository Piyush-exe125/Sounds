package dev.sounds;
import com.sedmelluq.discord.lavaplayer.player.*;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.*;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import java.util.*;
import java.io.*;

final class CheckPlayback {
    static class Fake extends Sounds {
        final String name;
        Fake(String name){this.name=name;}
        public String getSourceName(){return name;}
        public AudioItem loadItem(AudioPlayerManager manager,AudioReference ref){
            if(name.equals("soundcloud")&&!ref.identifier.startsWith("scsearch[1,1]"))
                throw new RuntimeException("Did not detect any supported formats");
            if(name.equals("youtube")&&ref.identifier.startsWith("https://")){
                var selected=new Song(this);
                if(!ref.identifier.contains("list="))return new Song(this,"Wqu4MRQOgyo");
                return new BasicAudioPlaylist("Mix",List.of(new Song(this),selected),selected,false);
            }
            return new BasicAudioPlaylist("Search",List.of(new Song(this)),null,true);
        }
        public boolean isTrackEncodable(AudioTrack t){return true;}
        public void encodeTrack(AudioTrack t,DataOutput out)throws IOException{out.writeUTF("ok");}
        public AudioTrack decodeTrack(AudioTrackInfo info,DataInput in)throws IOException{
            if(!"ok".equals(in.readUTF()))throw new IOException();
            return new Song(this);
        }
    }
    static class Song extends BaseAudioTrack {
        final Fake src;
        Song(Fake source){this(source,"id");}
        Song(Fake source,String id){super(new AudioTrackInfo("Khat","Singer",240000,id,false,"https://example.org"));src=source;}
        public AudioSourceManager getSourceManager(){return src;}
        public void process(LocalAudioTrackExecutor executor)throws Exception{
            if(src.name.equals("youtube"))throw new IOException("This video requires login.");
            var format=com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats.DISCORD_OPUS;
            executor.getAudioBuffer().consume(new com.sedmelluq.discord.lavaplayer.track.playback.ImmutableAudioFrame(
                20,format.silenceBytes(),100,format));
        }
        protected AudioTrack makeShallowClone(){return new Song(src);}
    }
    static void testLookup()throws Exception{
        var core=new Sounds();
        core.publicMetadata=false;
        var manager=new DefaultAudioPlayerManager();
        try{
            new Bind(core).configure(manager);
            manager.registerSourceManager(core);
            var youtube=new Fake("youtube"){
                public AudioItem loadItem(AudioPlayerManager m,AudioReference ref){
                    if(ref.identifier.startsWith("https:"))throw new IllegalStateException("This video requires login.");
                    return new BasicAudioPlaylist("search",List.of(new Song(this,"wrong000001"),new Song(this,"abcdefghijk")),null,true);
                }
            };
            manager.registerSourceManager(youtube);
            manager.registerSourceManager(new Fake("gaana"));
            String link="https://www.youtube.com/watch?v=abcdefghijk";
            var track=(Recovery)core.loadItem(manager,new AudioReference(link,null));
            if(!track.getIdentifier().equals("abcdefghijk"))throw new AssertionError("incorrect result");
            var player=manager.createPlayer();
            player.playTrack(track);
            if(player.provide(4,java.util.concurrent.TimeUnit.SECONDS)!=null||core.retries.sum()!=0)throw new AssertionError("unexpected backup frame");
            player.destroy();
            var recovered=core.loadItem(manager,new AudioReference(link+"&list=RDabcdefghijk",null));
            if(!(recovered instanceof Recovery r)||!r.getIdentifier().equals("abcdefghijk")||core.mixSeeds.sum()!=1)
                throw new AssertionError("Mix did not restore original video");
            for(String url:List.of(link+"&list=RDabcdefghijk&index=5",link+"&list=RDzzzzzzzzzzz",link+"&list=PLabcdefghijk","https://youtu.be/zzzzzzzzzzz")){
                try{core.loadItem(manager,new AudioReference(url,null));throw new AssertionError("wrong ID or playlist");}
                catch(IllegalStateException expected){}
            }
            if(core.videoRetries.sum()!=3||core.videoMatches.sum()!=2)throw new AssertionError();
            var canonical=new Fake("youtube"){
                public AudioItem loadItem(AudioPlayerManager m,AudioReference ref){
                    if(!link.equals(ref.identifier))throw new AssertionError(ref.identifier);
                    return new Song(this,"abcdefghijk");
                }
            };
            for(String url:List.of("https://youtu.be/abcdefghijk?si=123","https://music.youtube.com/watch?feature=share&v=abcdefghijk","https://youtube.com/shorts/abcdefghijk","https://www.youtube.com/embed/abcdefghijk")){
                var item=VideoLookup.load(core,manager,new AudioReference(url,null),canonical);
                if(!(item instanceof AudioTrack t)||!"abcdefghijk".equals(t.getIdentifier()))throw new AssertionError(url);
            }
            System.out.println("Video lookup failure -> exact second match -> YouTube only passed, rejected wrong ID and preserved playlist failure");
        }finally{manager.shutdown();}
    }
    static void test()throws Exception{
        testLookup();
        var core=new Sounds();
        var m=new DefaultAudioPlayerManager();
        try{
            new Bind(core).configure(m);
            m.registerSourceManager(core);
            for(String name:List.of("youtube","gaana","soundcloud"))m.registerSourceManager(new Fake(name));
            if(!(m.loadItemSync("scsearch:aarzu") instanceof AudioPlaylist)||core.formatErrors.sum()!=1)
                throw new AssertionError("SC unsupported result isolation");
            var results=(AudioPlaylist)m.loadItemSync("ytmsearch:Khat");
            if(!results.isSearchResult()||!(results.getTracks().get(0) instanceof Recovery))throw new AssertionError();
            if(Sounds.youtubeUrl("https://youtube.com.example.org/watch?v=123")||
               !(m.loadItemSync("https://youtu.be/Wqu4MRQOgyo") instanceof Recovery))throw new AssertionError();
            var mix=(AudioPlaylist)m.loadItemSync("https://www.youtube.com/watch?v=Wqu4MRQOgyo&list=RDWqu4MRQOgyo");
            if(mix.isSearchResult()||mix.getTracks().size()!=2||mix.getTracks().stream().anyMatch(t->!(t instanceof Recovery))
                ||mix.getSelectedTrack()!=mix.getTracks().get(1))throw new AssertionError("Mix selection");
            var t=(Recovery)mix.getSelectedTrack();
            var decoded=(Recovery)m.decodeTrackDetails(t.getInfo(),m.encodeTrackDetails(t));
            for(var direct:List.of(decoded,(Recovery)results.getTracks().get(0))){
                try{
                    direct.run(new Recovery.Attempt(){
                        public boolean started(){return false;}
                        public void play(InternalAudioTrack tr)throws Exception{
                            if(!"youtube".equals(tr.getSourceManager().getSourceName()))throw new AssertionError("provider switch");
                            throw new IOException("unavailable");
                        }
                    });
                    throw new AssertionError("expected original playback error");
                }catch(IOException expected){}
                core.success("youtube",direct.getIdentifier());
            }
            if(core.retries.sum()!=0)throw new AssertionError("unexpected YouTube fallback");
            // Catalog-origin requests still allow switching audio providers.
            decoded=new Recovery(core,decoded.primary,decoded.getInfo());
            var names=new ArrayList<String>();
            decoded.run(new Recovery.Attempt(){
                public boolean started(){return false;}
                public void play(InternalAudioTrack tr)throws Exception{
                    names.add(tr.getSourceManager().getSourceName());
                    if(names.size()==1)throw new IOException("This video requires login.");
                    if(names.size()==2)throw new IOException("unavailable");
                }
            });
            if(!names.equals(List.of("youtube","gaana","soundcloud"))||core.cooling("youtube")||
                !core.coolingTrack("youtube",decoded.getIdentifier())||core.coolingTrack("youtube","another1234")||
                core.retries.sum()!=2||core.loginFailures.sum()!=1)throw new AssertionError(names);
            core.success("youtube",decoded.getIdentifier());
            core.until.clear();
            for(boolean started:List.of(true,false)){
                try{
                    decoded.run(new Recovery.Attempt(){
                        public boolean started(){return started;}
                        public void play(InternalAudioTrack tr)throws Exception{
                            if(!started)throw new InterruptedException();
                            throw new IOException();
                        }
                    });
                    throw new AssertionError();
                }catch(IOException|InterruptedException expected){}
            }
            if(core.retries.sum()!=2)throw new AssertionError();
            var player=m.createPlayer();
            player.playTrack(decoded.makeClone());
            var frame=player.provide(4,java.util.concurrent.TimeUnit.SECONDS);
            if(frame==null||frame.getTimecode()!=20||core.retries.sum()!=3)throw new AssertionError("Missing recovered audio");
            // A consumer can read the frame before Meter.consume records its counters.
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
            while(core.meter.providers.get("gaana").started.sum()==0 && System.nanoTime()<deadline)
                Thread.sleep(5);
            player.destroy();
            if(core.meter.frames.sum()<1||core.meter.report().get("averageOutputKbps")==null||
               core.meter.providers.get("gaana").started.sum()<1||
               core.meter.providers.get("youtube").failures.sum()<1)throw new AssertionError("meter");
            System.out.println("Observed encoded frame bytes and provider startup outcomes");
            System.out.println("Recovered Opus frame through real LocalAudioTrackExecutor");
            System.out.println("Direct YTM, track codec, login, cooldown, Gaana to SoundCloud, stop and partial playback passed");
        }finally{m.shutdown();}
    }
}
