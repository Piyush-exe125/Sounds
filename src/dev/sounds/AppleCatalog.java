package dev.sounds;
import com.sedmelluq.discord.lavaplayer.track.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.Semaphore;

final class AppleCatalog {
    private static final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final Semaphore slots=new Semaphore(3);
    private static final ObjectMapper mapper=new ObjectMapper();
    static String match(String body) throws Exception {
        var row=mapper.readTree(body).path("results").path(0);
        String title=row.path("trackName").asText("").replace('|',' ').strip();
        String artist=row.path("artistName").asText("").replace('|',' ').strip();
        if(title.isBlank()||artist.isBlank())return null;
        return title+" "+artist+"|"+row.path("trackTimeMillis").asLong()/1000;
    }
    static String lookupPath(String link){
        if(!Mirror.host(link).equals("applemusic"))return null;
        var u=URI.create(link);
        var parts=u.getPath().split("/");
        if(parts.length<4||!parts[1].matches("[a-zA-Z]{2}"))return null;
        String region=parts[1].toUpperCase(java.util.Locale.ROOT);
        String id=parts[parts.length-1];
        boolean album=parts[2].equals("album");
        if(!album&&!parts[2].equals("song"))return null;
        if(u.getRawQuery()!=null)for(String pair:u.getRawQuery().split("&")){
            if(pair.matches("i=[0-9]{1,18}")){id=pair.substring(2);album=false;break;}
        }
        if(!id.matches("[0-9]{1,18}"))return null;
        return "lookup?country="+region+"&id="+id+(album?"&entity=song&limit=200":"");
    }
    static AudioItem parse(Sounds core,String path,String body)throws Exception{
        boolean search=path.startsWith("search?");
        var tracks=new java.util.ArrayList<AudioTrack>();
        String name=search?"Apple Music search":"Apple Music";
        for(var row:mapper.readTree(body).path("results")){
            if("collection".equals(row.path("wrapperType").asText()))name=row.path("collectionName").asText(name);
            if(!"song".equals(row.path("kind").asText()))continue;
            String title=row.path("trackName").asText(""),artist=row.path("artistName").asText("");
            String id=row.path("trackId").asText("");
            if(title.isBlank()||artist.isBlank()||id.isBlank())continue;
            var info=new AudioTrackInfo(title,artist,row.path("trackTimeMillis").asLong(),id,false,
                row.path("trackViewUrl").asText(null),row.path("artworkUrl100").asText(null),null);
            tracks.add(new Mirror(core,"applemusic",info));
        }
        if(tracks.isEmpty())return null;
        if(!search&&!path.contains("entity=song"))return tracks.get(0);
        return new BasicAudioPlaylist(name,tracks,null,search);
    }
    static AudioItem load(Sounds core,String path){
        if(path==null||!slots.tryAcquire())return null;
        try{
            var req=HttpRequest.newBuilder(URI.create("https://itunes.apple.com/"+path)).timeout(Duration.ofSeconds(4)).build();
            for(int attempt=0;attempt<2;attempt++){
                try{
                    var resp=client.send(req,HttpResponse.BodyHandlers.ofString());
                    if(resp.statusCode()==200){
                        var item=parse(core,path,resp.body());
                        if(item!=null||!path.startsWith("lookup?"))return item;
                    }else if(resp.statusCode()<500)return null;
                }catch(java.io.IOException failure){if(attempt==1)throw failure;}
                if(attempt==0)Thread.sleep(150);
            }
            return null;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return null;}
        catch(Exception e){core.failures.increment();return null;}
        finally{slots.release();}
    }
}
