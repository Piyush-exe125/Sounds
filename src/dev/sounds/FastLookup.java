package dev.sounds;

import com.sedmelluq.discord.lavaplayer.track.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.*;
import static java.util.concurrent.TimeUnit.*;

final class FastLookup {
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(8,8,30,SECONDS,
        new ArrayBlockingQueue<>(32),job->{
            Thread thread=new Thread(job,"sounds-provider");
            thread.setDaemon(true);
            return thread;
        });
    private final ThreadLocal<Boolean> inside=new ThreadLocal<>();
    final LongAdder backups=new LongAdder(),timeouts=new LongAdder(),busy=new LongAdder(),hits=new LongAdder();
    boolean enabled=true,parallel=true;
    int maxEntries=512,trackTTL=600,playlistTTL=300;
    int size(){return cache.size();}
    private record Entry(long expires,AudioItem value){}
    private final Map<String,Entry> cache=Collections.synchronizedMap(new LinkedHashMap<>(){
        private static final long serialVersionUID=1L;
        protected boolean removeEldestEntry(Map.Entry<String,Entry> e){return size()>maxEntries;}
    });
    FastLookup(){workers.allowCoreThreadTimeOut(true);}
    private static AudioItem copy(AudioItem value){
        if(value instanceof AudioTrack t)return t.makeClone();
        var list=(AudioPlaylist)value;
        AudioTrack selected=null;
        var result=new ArrayList<AudioTrack>();
        for(var track:list.getTracks()){
            var clone=track.makeClone();
            if(track==list.getSelectedTrack())selected=clone;
            result.add(clone);
        }
        return new BasicAudioPlaylist(list.getName(),result,selected,list.isSearchResult());
    }
    final LongAdder shared=new LongAdder();
    private final ConcurrentMap<String,CompletableFuture<AudioItem>> pendingLoads=new ConcurrentHashMap<>();
    AudioItem cached(String key,Supplier<AudioItem> loader){
        var future=new CompletableFuture<AudioItem>();
        var active=pendingLoads.putIfAbsent(key,future);
        if(active!=null){
            shared.increment();
            try{
                var item=active.get(11,SECONDS);
                return item==null?null:copy(item);
            }catch(InterruptedException ex){Thread.currentThread().interrupt();return null;}
            catch(TimeoutException ex){timeouts.increment();return null;}
            catch(ExecutionException|RuntimeException ex){return null;}
        }
        try{
            var item=load(key,loader);
            if(item!=null&&!Sounds.tracks(item).isEmpty()){
                try{future.complete(copy(item));}catch(RuntimeException ignored){future.complete(null);}
            }
            return item;
        }finally{future.complete(null);pendingLoads.remove(key,future);}
    }
    private AudioItem load(String key,Supplier<AudioItem> loader){
        if(!enabled)return loader.get();
        var saved=cache.get(key);
        if(saved!=null&&saved.expires<=System.nanoTime()){cache.remove(key,saved);saved=null;}
        if(saved!=null){
            try{var value=copy(saved.value);hits.increment();return value;}
            catch(RuntimeException e){cache.remove(key);}
        }
        var item=loader.get();
        var tracks=Sounds.tracks(item);
        if(!tracks.isEmpty()&&tracks.size()<=100&&tracks.stream().noneMatch(t->t.getInfo().isStream)){
            try{
                if(cache.size()>=maxEntries){
                    synchronized(cache){long now=System.nanoTime();cache.values().removeIf(e->e.expires<=now);}
                }
                cache.put(key,new Entry(System.nanoTime()+SECONDS.toNanos(item instanceof AudioPlaylist?playlistTTL:trackTTL),copy(item)));}
            catch(RuntimeException ignored){/* Some third-party tracks do not implement cloning. */}
        }
        return item;
    }
    // Delay secondary work until the preferred provider is slow or returns no strong result.
    <T> T first(List<String> order,int grace,Function<String,T> task,ToIntFunction<T> score,int target){
        return first(order,grace,task,score,target,4500);
    }
    <T> T first(List<String> order,int grace,Function<String,T> task,ToIntFunction<T> score,int target,int budgetMs){
        if(order.isEmpty()||Thread.currentThread().isInterrupted())return null;
        if(Boolean.TRUE.equals(inside.get()))return null;
        var queue=new ExecutorCompletionService<T>(workers);
        var pending=new ArrayList<Future<T>>();
        long end=System.nanoTime()+MILLISECONDS.toNanos(budgetMs),next=0;
        int index=0,active=0,high=Integer.MIN_VALUE;
        T best=null;
        try{
            while(index<order.size()||active>0){
                long now=System.nanoTime();
                if(now>=end){timeouts.increment();break;}
                if(index<order.size()&&(active==0||(parallel&&now>=next))){
                    String provider=order.get(index++);
                    try{
                        pending.add(queue.submit(()->{
                            inside.set(true);
                            try{return task.apply(provider);}finally{inside.remove();}
                        }));
                        if(active>0)backups.increment();
                        active++;
                        next=now+MILLISECONDS.toNanos(grace);
                    }catch(RejectedExecutionException e){busy.increment();}
                    continue;
                }
                long until=parallel&&index<order.size()?Math.min(end,next):end;
                var done=queue.poll(until-now,NANOSECONDS);
                if(done==null)continue;
                active--;
                try{
                    T value=done.get();
                    if(value!=null){
                        int rank=score.applyAsInt(value);
                        if(rank>=target)return value;
                        if(rank>high){best=value;high=rank;}
                    }
                }catch(ExecutionException e){
                    if(e.getCause() instanceof Error error)throw error;
                }
            }
            return best;
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();return null;
        }finally{
            for(var f:pending)if(!f.isDone())f.cancel(true);
        }
    }
    void clear(){cache.clear();}
    void close(){workers.shutdownNow();clear();}
}
