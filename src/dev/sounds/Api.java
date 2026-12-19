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
   return Map.of("version","3.1.3","configured",core.providers,"queries",core.searches.sum(),"redirects",core.redirects.sum(),"catalogSize",core.routes.library.size(),
     "misses",core.misses.sum(),"cacheHits",core.hits.sum(),"sourceErrors",core.failures.sum());
 }
 @GetMapping("/mirrors")
 public Object mirrors(){return Map.of("textFallbacks",core.textFallbacks.sum(),"youtubeMatches",core.youtubeMatches.sum(),"alternateMatches",core.catalogFallbacks.sum(),
    "noMatch",core.catalogMisses.sum(),"catalogs",Sounds.catalogs,"order",Mirror.ORDER);}
 @GetMapping("/speed")
 public Object speed(){
   return Map.of("coalesced",core.fast.shared.sum(),"providerCacheHits",core.fast.hits.sum(),"parallelBackups",core.fast.backups.sum(),
     "timeouts",core.fast.timeouts.sum(),"saturated",core.fast.busy.sum());
 }
 @GetMapping("/quality")
 public Object quality(){
   var config=core.manager.getConfiguration();
   var format=config.getOutputFormat();
   var result=new LinkedHashMap<String,Object>();
   result.put("masterPeakCeiling",core.metrics.ceiling);
   result.put("defaultMode",core.mode);
   result.put("filters",((Map<?,?>)filters()).get(core.mode));
   result.put("codec",format.codecName());
   result.put("sampleRate",format.sampleRate);
   result.put("channels",format.channelCount);
   result.put("opusQuality",config.getOpusEncodingQuality());
   result.put("resampling",config.getResamplingQuality().name());
   result.put("monitoring",core.monitoring);
   result.put("eqFrequenciesHz",Master.HZ);
   if(core.monitoring){
     result.put("output",core.meter.report());
     result.put("mastering",core.metrics.report());
   }
   var f=core.fast;
   result.put("cache",Map.of("enabled",f.enabled,"entries",f.size(),"maxEntries",f.maxEntries,
       "trackTTL",f.trackTTL,"playlistTTL",f.playlistTTL));
   return result;
 }
 @GetMapping("/stats")
 public Object stats(){
   return Map.of("mixSeedRecoveries",core.mixSeeds.sum(),"publicMetadataMatches",core.publicMatches.sum(),"videoLookupRetries",core.videoRetries.sum(),"videoLookupMatches",core.videoMatches.sum(),"attempts",core.attempts,"failures",core.errors,"mirrorsWithFramesAt5s",core.started.sum());
 }
 @GetMapping("/providers")
 public Object providers(){return core.stability.report();}
 @GetMapping("/performance")
 public Object performance(){
   var r=Runtime.getRuntime();
   return Map.of("pool",core.fast.report(),"lookup",speed(),"heapUsedBytes",r.totalMemory()-r.freeMemory(),
        "heapMaxBytes",r.maxMemory(),"processors",r.availableProcessors());
 }
 @GetMapping("/engine")
 public Object engine(){return core.engine.report();}
 @GetMapping("/diagnostics")
 public Object diagnostics(){
    return Map.of("status",status(),"health",health(),"providers",providers(),"performance",performance(),
        "engine",engine(),"fallbackDelayMs",core.fast.fallbackDelayMs,"mirrorTimeoutMs",core.stability.budget,"streamRefresh",core.stability.refresh,"maxRetries",core.stability.retries);
 }
 @GetMapping("/health")
 public Object health(){return core.health();}
 @GetMapping("/routes")
 public Object routes(){return Map.of("catalogSearch","sounds:itunes:","aliases",Routes.prefixes,"catalog",core.routes.library.keySet());}
 @GetMapping("/filters")
 public Object filters(){
   var presets=new LinkedHashMap<String,Object>();
   presets.put("off",Map.of());
   presets.put("ultra",Map.of());
   presets.put("ultrapro",Map.of());
   for(String mode:Master.MODES)
     presets.put(mode,Map.of("pluginFilters",Map.of("sounds",Map.of("mode",mode))));
   presets.put("original",Map.of());
   for(String mode:List.of("balanced","night","room","limit","studio","cinema","basspro"))
     presets.put(mode,Map.of("pluginFilters",Map.of("sounds",Map.of("mode",mode))));
   presets.put("slowedRoom",Map.of("pluginFilters",Map.of("sounds",Map.of("mode","room")),
       "timescale",Map.of("speed",.87,"pitch",.92)));
   presets.put("vocal",Map.of("volume",.84,"equalizer",List.of(Map.of("band",7,"gain",.08),Map.of("band",8,"gain",.10))));
   presets.putAll(Map.of("karaoke",Map.of("karaoke",Map.of("level",1.0,"monoLevel",1.0,"filterBand",220,"filterWidth",100)),
     "lofi",Map.of("lowPass",Map.of("smoothing",14.0),"timescale",Map.of("speed",0.92,"pitch",0.94)),
     "tremolo",Map.of("tremolo",Map.of("frequency",4.0,"depth",0.4)),
     "vibrato",Map.of("vibrato",Map.of("frequency",4.0,"depth",0.35)),
     "nightcore",Map.of("timescale",Map.of("speed",1.15,"pitch",1.15)),
     "vaporwave",Map.of("timescale",Map.of("speed",0.85,"pitch",0.9)),
     "8d",Map.of("rotation",Map.of("rotationHz",0.2)),
     "bass",Map.of("volume",.75,"equalizer",List.of(Map.of("band",0,"gain",0.22),Map.of("band",1,"gain",0.18)))));
   return presets;
 }
 private JsonNode fetch(String endpoint)throws Exception{
   if(!slots.tryAcquire())throw new java.io.IOException();
   try{
     HttpRequest request=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(6))
       .header("User-Agent","Sounds/3.1.3 Lavalink plugin").build();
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
 @GetMapping("/stations")
 public Object stations(@RequestParam("name")String name){
   if(name.isBlank()||name.length()>80)return Map.of("error","invalid station");
   try{
     var rows=fetch("https://de1.api.radio-browser.info/json/stations/search?hidebroken=true&limit=20&order=clickcount&reverse=true&name="+enc(name));
     var results=new ArrayList<Object>();
     for(var row:rows){
       String link=row.path("url_resolved").asText("");
       if(Routes.https(link)&&row.path("lastcheckok").asInt()==1)
         results.add(Map.of("name",row.path("name").asText(),"url",link,"codec",row.path("codec").asText(),"kbps",row.path("bitrate").asInt()));
     }
     return Map.of("stations",results);
   }catch(Exception e){return Map.of("error","radio directory unavailable");}
 }
 @GetMapping("/podcasts")
 public Object podcasts(@RequestParam("name")String name){
   if(name.isBlank()||name.length()>100)return Map.of("error","invalid podcast");
   try{
     var rows=fetch("https://itunes.apple.com/search?country=IN&media=podcast&entity=podcastEpisode&limit=15&term="+enc(name));
     var results=new ArrayList<Object>();
     for(var row:rows.path("results")){
       String link=row.path("episodeUrl").asText("");
       if(Routes.https(link))results.add(Map.of("title",row.path("trackName").asText(),"show",row.path("collectionName").asText(),"url",link));
     }
     return Map.of("episodes",results);
   }catch(Exception e){return Map.of("error","podcast directory unavailable");}
 }
}
