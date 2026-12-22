package dev.sounds;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.regex.*;
import com.sedmelluq.discord.lavaplayer.track.*;

final class Stability {
    final LongAdder emptyAttempts=new LongAdder(), filterErrors=new LongAdder();
    boolean refresh=true, strict=true, warm=true;
    int retries=2, cooldown=90, budget=4000, maxParallel=4;
    final LongAdder reopens=new LongAdder(), misses=new LongAdder(), warmed=new LongAdder(), rejected=new LongAdder();
    private static final Pattern CLIENT=Pattern.compile("Client \\[([A-Z0-9_]{1,32})\\] failed:");
    private static final Set<String> clients=Set.of("WEB","MWEB","WEB_EMBEDDED_PLAYER","ANDROID_VR","ANDROID","IOS","MUSIC","TVHTML5","TVHTML5_SIMPLY","ANDROID_MUSIC","TV");
    private final Map<String,LongAdder> clientFailures=new ConcurrentHashMap<>(), reasons=new ConcurrentHashMap<>();
    private final Map<String,Pool> pools=new ConcurrentHashMap<>();
    static class Pool {
        final AtomicInteger active=new AtomicInteger();
        final LongAdder total=new LongAdder(),hits=new LongAdder(),elapsed=new LongAdder();
        final AtomicLong average=new AtomicLong();
        Map<String,Object> report(){
            return Map.of("active",active.get(),"lookups",total.sum(),"matched",hits.sum(),
                "meanMs",elapsed.sum()/Math.max(1,total.sum()),"recentMs",average.get());
        }
    }
    AudioItem lookup(String engine,java.util.function.Supplier<AudioItem> loader){
        var p=pools.computeIfAbsent(engine,k->new Pool());
        if(p.active.incrementAndGet()>maxParallel){p.active.decrementAndGet();rejected.increment();return null;}
        long start=System.nanoTime();
        try{
            var item=loader.get();
            if(!Sounds.tracks(item).isEmpty())p.hits.increment();
            return item;
        }finally{
            p.active.decrementAndGet();
            if(!Thread.currentThread().isInterrupted()){
                long ms=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
                p.elapsed.add(ms);p.total.increment();
                p.average.updateAndGet(old->old==0?ms:(old*3+ms)/4);
            }
        }
    }
    int penalty(String engine){
        Pool p=pools.get(engine);
        return p==null||p.total.sum()<4?0:(int)Math.min(10,p.average.get()/400);
    }
    void note(Throwable error){
        String message=error.toString();
        var m=CLIENT.matcher(message);
        for(int i=0;i<24&&m.find();i++){
            String key=clients.contains(m.group(1))?m.group(1):"OTHER";
            clientFailures.computeIfAbsent(key,k->new LongAdder()).increment();
        }
        Set<String> seen=new HashSet<>();
        if(Recovery.interruptedStream(error))seen.add("stream");
        if(Recovery.login(error))seen.add("login");
        for(int i=0;error!=null&&i<10;i++,error=error.getCause()){
            String lower=error.toString().toLowerCase(Locale.ROOT);
            if(lower.contains("cipher")||lower.contains("sig function")||lower.contains("action functions"))seen.add("cipher");
            if(lower.contains("format")||lower.contains("no supported audio"))seen.add("format");
            if(lower.contains("network is unreachable")||lower.contains("no route to host"))seen.add("network");
            if(lower.contains("timed out")||lower.contains("timeoutexception"))seen.add("timeout");
            if(lower.contains("unknownhostexception"))seen.add("dns");
            if(lower.contains("unavailable"))seen.add("unavailable");
            if(Recovery.TEMPORARY.matcher(lower).find())seen.add("upstream5xx");
        }
        if(seen.isEmpty())seen.add("other");
        for(String reason:seen)reasons.computeIfAbsent(reason,k->new LongAdder()).increment();
    }
    Map<String,Object> report(){
        var data=new TreeMap<String,Object>();
        pools.forEach((key,p)->data.put(key,p.report()));
        return Map.of("emptyAttempts",emptyAttempts.sum(),"search",data,"youtubeClientFailures",clientFailures,"youtubeFailureTypes",reasons,
            "perProviderLimit",maxParallel,"limited",rejected.sum(),"reopened",reopens.sum(),
            "noMirror",misses.sum(),"filterErrors",filterErrors.sum(),"backupLookupsStarted",warmed.sum());
    }
    static boolean variant(String original,String candidate){
        var a=Sounds.words(original);var b=Sounds.words(candidate);
        for(String tag:List.of("remix","cover","sped","slowed","karaoke","instrumental","live","acoustic","nightcore","lofi","reverb","jukebox","mashup","medley"))
            if(a.contains(tag)!=b.contains(tag))return true;
        return false;
    }
}
