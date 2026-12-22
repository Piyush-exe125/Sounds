package dev.sounds;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/v4/sounds")
public class Api {
 private final Sounds core;
 public Api(Sounds core){this.core=core;}
 @GetMapping("/status")
 public Object status(){
   return Map.of("version","5.1.1","configured",core.providers,"queries",core.searches.sum(),"redirects",core.redirects.sum(),"catalogSize",core.routes.library.size(),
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
}
