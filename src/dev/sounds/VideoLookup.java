package dev.sounds;
import java.net.URI;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.track.*;

final class VideoLookup {
    static String id(String link){
        if(!Sounds.youtubeUrl(link))return null;
        URI uri=URI.create(link);
        String path=uri.getRawPath(),query=uri.getRawQuery(),video=null;
        if(query!=null)for(String pair:query.split("&")){
            if(pair.startsWith("list=")||pair.startsWith("index="))return null;
            if(path.equals("/watch")&&pair.startsWith("v=")){
                if(video!=null)return null;
                video=pair.substring(2);
            }
        }
        if("youtu.be".equalsIgnoreCase(uri.getHost()))video=path.isEmpty()?null:path.substring(1);
        else if(path.matches("/(shorts|embed|live)/[A-Za-z0-9_-]{11}"))video=path.substring(path.lastIndexOf('/')+1);
        return video!=null&&video.matches("[A-Za-z0-9_-]{11}")?video:null;
    }
    static String mixSeed(String link){
        if(!Sounds.youtubeUrl(link))return null;
        var uri=URI.create(link);
        String query=uri.getRawQuery();
        if(!"/watch".equals(uri.getRawPath())||query==null)return null;
        String video=null,list=null;
        for(String part:query.split("&")){
            if(part.startsWith("index="))return null;
            if(part.startsWith("v=")){
                if(video!=null)return null;
                video=part.substring(2);
            }else if(part.startsWith("list=")){
                if(list!=null)return null;
                list=part.substring(5);
            }
        }
        return video!=null&&video.matches("[A-Za-z0-9_-]{11}")&&("RD"+video).equals(list)?video:null;
    }
    static AudioItem load(Sounds core,AudioPlayerManager m,AudioReference ref,
            com.sedmelluq.discord.lavaplayer.source.AudioSourceManager src){
        String link=ref.identifier;
        String video=id(link);
        var request=video==null?ref:new AudioReference("https://www.youtube.com/watch?v="+video,null);
        RuntimeException failure=null;
        try{
            var item=link.contains("list=")&&link.length()<512
                ?core.fast.cached(link,()->src.loadItem(m,ref)):src.loadItem(m,request);
            if(video!=null&&(!(item instanceof AudioTrack t)||!video.equals(t.getIdentifier())))item=null;
            if(item!=null&&item!=AudioReference.NO_TRACK&&
               (!(item instanceof AudioPlaylist p)||!p.getTracks().isEmpty()||mixSeed(link)==null||!core.autoRecovery))
                return core.wrapResult(item);
        }catch(RuntimeException ex){
            if(Recovery.cancelled(ex)||!core.autoRecovery)throw ex;
            failure=ex;
        }
        String seed=mixSeed(link);
        if(seed!=null&&core.autoRecovery&&!Thread.currentThread().isInterrupted()){
            var single=load(core,m,new AudioReference("https://www.youtube.com/watch?v="+seed,null),src);
            if(single instanceof AudioTrack t&&
              (seed.equals(t.getIdentifier())||t instanceof Mirror&&seed.equals(id(t.getInfo().uri)))){
                core.mixSeeds.increment();
                Mirror.log.info("Sounds unavailable Mix recovered its selected video only");
                return t;
            }
        }
        if(video!=null&&core.autoRecovery&&!Thread.currentThread().isInterrupted()){
            core.videoRetries.increment();
            for(String prefix:new String[]{"ytsearch","ytmsearch"}){
                if(Thread.currentThread().isInterrupted())break;
                var results=core.lookup(m,prefix,video);
                for(var track:Sounds.tracks(results)){
                    if(track.getSourceManager()!=src||!video.equals(track.getInfo().identifier))continue;
                    core.videoMatches.increment();
                    Mirror.log.info("Sounds recovered video metadata via {} with exact ID",prefix);
                    return core.protect(track);
                }
            }
            if(core.publicMetadata&&!Thread.currentThread().isInterrupted()){
                var item=PublicCatalog.load(core,PublicCatalog.video(video));
                if(item instanceof AudioTrack metadata){
                    String query=Mirror.query(metadata.getInfo());
                    if(!query.isBlank()&&!Thread.currentThread().isInterrupted()){
                        for(var hit:Sounds.tracks(core.lookup(m,"ytsearch",query))){
                            if(hit.getSourceManager()==src&&video.equals(hit.getIdentifier())){
                                core.videoMatches.increment();
                                return core.protect(hit);
                            }
                        }
                    }
                    Mirror.log.info("Sounds recovered public video metadata via oEmbed, looking for alternate audio");
                    return item;
                }
            }
            Mirror.log.info("Sounds video lookup found no exact ID match");
        }
        if(failure!=null)throw failure;
        return AudioReference.NO_TRACK;
    }
}
