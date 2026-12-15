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
    static AudioItem load(Sounds core,AudioPlayerManager m,AudioReference ref,
            com.sedmelluq.discord.lavaplayer.source.AudioSourceManager src){
        String link=ref.identifier;
        RuntimeException failure=null;
        try{
            var item=link.contains("list=")&&link.length()<512
                ?core.fast.cached(link,()->src.loadItem(m,ref)):src.loadItem(m,ref);
            if(item!=null&&item!=AudioReference.NO_TRACK)return core.wrapResult(item);
        }catch(RuntimeException ex){
            if(Recovery.cancelled(ex)||!core.autoRecovery)throw ex;
            failure=ex;
        }
        String video=id(link);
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
                if(item!=null){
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
