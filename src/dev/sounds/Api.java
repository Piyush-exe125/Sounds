package dev.sounds;
import org.springframework.web.bind.annotation.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import com.fasterxml.jackson.databind.*;

@RestController
@RequestMapping("/v4/sounds")
public class Api {
 private final Sounds core;
 private final Semaphore slots=new Semaphore(4);
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
 private final ObjectMapper json=new ObjectMapper();
 public Api(Sounds core){this.core=core;}
 @GetMapping("/status")
 public Object status(){
   return Map.of("version","0.4.0","configured",core.providers,"queries",core.searches.sum(),"redirects",core.redirects.sum(),"catalogSize",core.routes.library.size(),
     "misses",core.misses.sum(),"cacheHits",core.hits.sum(),"sourceErrors",core.failures.sum());
 }
 @GetMapping("/mirrors")
 public Object mirrors(){return Map.of("textFallbacks",core.textFallbacks.sum(),"youtubeMatches",core.youtubeMatches.sum(),"alternateMatches",core.catalogFallbacks.sum(),
    "noMatch",core.catalogMisses.sum(),"catalogs",Sounds.catalogs,"order",List.of("ytsearch","ytmsearch"));}
 @GetMapping("/speed")
 public Object speed(){
   return Map.of("providerCacheHits",core.fast.hits.sum(),"parallelBackups",core.fast.backups.sum(),
     "timeouts",core.fast.timeouts.sum(),"saturated",core.fast.busy.sum());
 }
 @GetMapping("/health")
 public Object health(){return core.health();}
 @GetMapping("/routes")
 public Object routes(){return Map.of("catalogSearch","sounds:itunes:","aliases",Routes.prefixes,"catalog",core.routes.library.keySet());}
 @GetMapping("/filters")
 public Object filters(){
   return Map.of("karaoke",Map.of("karaoke",Map.of("level",1.0,"monoLevel",1.0,"filterBand",220,"filterWidth",100)),
     "lofi",Map.of("lowPass",Map.of("smoothing",14.0),"timescale",Map.of("speed",0.92,"pitch",0.94)),
     "tremolo",Map.of("tremolo",Map.of("frequency",4.0,"depth",0.4)),
     "vibrato",Map.of("vibrato",Map.of("frequency",4.0,"depth",0.35)),
     "nightcore",Map.of("timescale",Map.of("speed",1.15,"pitch",1.15)),
     "vaporwave",Map.of("timescale",Map.of("speed",0.85,"pitch",0.9)),
     "8d",Map.of("rotation",Map.of("rotationHz",0.2)),
     "bass",Map.of("equalizer",List.of(Map.of("band",0,"gain",0.22),Map.of("band",1,"gain",0.18))));
 }
 private JsonNode fetch(String endpoint)throws Exception{
   if(!slots.tryAcquire())throw new java.io.IOException();
   try{
     HttpRequest request=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(6))
       .header("User-Agent","Sounds/0.4.0 Lavalink plugin").build();
     var response=http.send(request,HttpResponse.BodyHandlers.ofByteArray());
     if(response.statusCode()==404)return json.nullNode();
     if(response.statusCode()!=200||response.body().length>2000000)throw new java.io.IOException();
     return json.readTree(response.body());
   }catch(InterruptedException e){Thread.currentThread().interrupt();throw e;}
   finally{slots.release();}
 }
 static String enc(String value){return URLEncoder.encode(value,java.nio.charset.StandardCharsets.UTF_8);}
 @GetMapping("/lyrics")
 public Object lyrics(@RequestParam("title")String title,@RequestParam("artist")String artist){
   if(title.isBlank()||artist.isBlank()||title.length()+artist.length()>240)return Map.of("error","invalid input");
   try{
     var x=fetch("https://lrclib.net/api/get?track_name="+enc(title)+"&artist_name="+enc(artist));
     if(x.isNull())return Map.of("found",false);
     return Map.of("found",true,"plain",x.path("plainLyrics").asText(""),"synced",x.path("syncedLyrics").asText(""),
       "instrumental",x.path("instrumental").asBoolean());
   }catch(Exception e){return Map.of("error","lyrics unavailable");}
 }
 @GetMapping("/radio")
 public Object radio(@RequestParam("artist")String artist,@RequestParam(value="exclude",defaultValue="")String exclude){
   if(artist.isBlank()||artist.length()>120)return Map.of("error","invalid artist");
   try{
     var tracks=new LinkedHashSet<String>();
     var x=fetch("https://itunes.apple.com/search?country=IN&entity=song&attribute=artistTerm&limit=25&term="+enc(artist));
     for(var row:x.path("results")){
       String title=row.path("trackName").asText(""),author=row.path("artistName").asText("");
       if(!title.isBlank()&&!title.equalsIgnoreCase(exclude)&&!author.isBlank())
         tracks.add("sounds:"+title+" "+author+"|"+row.path("trackTimeMillis").asLong()/1000);
     }
     return Map.of("queries",tracks.stream().limit(10).toList());
   }catch(Exception e){return Map.of("error","catalog unavailable");}
 }
}
