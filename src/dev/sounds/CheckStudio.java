package dev.sounds;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.sedmelluq.discord.lavaplayer.filter.FloatPcmAudioFilter;
import com.sedmelluq.discord.lavaplayer.track.*;

final class CheckStudio {
    static void test() throws Exception {
        var sink=new FloatPcmAudioFilter(){
            public void process(float[][] b,int offset,int count){}
            public void flush(){}
            public void close(){}
            public void seekPerformed(long a,long b){}
        };
        for(String mode:List.of("balanced","night","limit","room","cinema","studio","basspro")){
            var f=new Studio.Processor(mode,48000,2,sink);
            float[][] b=new float[2][96002];
            for(var ch:b){Arrays.fill(ch,.6f);ch[1]=2;ch[100]=Float.NaN;}
            f.process(b,1,96000);
            for(float[] ch:b){
                if(ch[0]!=.6f||ch[96001]!=.6f)throw new AssertionError("offset");
                for(float x:ch)if(!Float.isFinite(x)||Math.abs(x)>.94001)throw new AssertionError(mode);
                if(mode.equals("night")&&ch[95999]>.12)throw new AssertionError("level");
                Arrays.fill(ch,0);
            }
            f.seekPerformed(0,0);
            f.process(b,0,4800);
            for(var ch:b)for(float x:ch)if(x!=0)throw new AssertionError("seek");
        }
        if(Studio.Processor.peak(new float[]{-1,1,1},-1)<=1)throw new AssertionError("inter-sample peak");
        var sounds=new Sounds();
        var info=new AudioTrackInfo("Song","Singer - Topic",200000,"x",false,null);
        if(sounds.qualityRank("ytsearch","Song",info,90)!=95)throw new AssertionError("Ultra rank");
        var counter=new Meter.Counter();counter.failures.add(6);
        sounds.meter.providers.put("youtube",counter);
        if(sounds.qualityRank("ytsearch","Song",info,90)>=90)throw new AssertionError("Provider penalty");
        sounds.mode="original";
        if(sounds.qualityRank("ytsearch","Song",info,90)!=90)throw new AssertionError("Original");
        sounds.shutdown();
        var cache=new FastLookup();
        var count=new AtomicInteger();
        var fake=new CheckPlayback.Fake("youtube");
        var ready=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try{
            Callable<AudioItem> task=()->cache.cached("check",()->{
                count.incrementAndGet();ready.countDown();
                try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError();}
                return new CheckPlayback.Song(fake);
            });
            var first=pool.submit(task);
            if(!ready.await(2,TimeUnit.SECONDS))throw new AssertionError();
            var second=pool.submit(task);
            for(int i=0;i<100&&cache.shared.sum()==0;i++)Thread.sleep(10);
            release.countDown();
            var a=first.get();var b=second.get();
            if(a==null||b==null||a==b||count.get()!=1||cache.shared.sum()!=1)throw new AssertionError("coalescing");
        }finally{release.countDown();pool.shutdownNow();cache.close();fake.shutdown();}
        if(Mirror.rank(new AudioTrackInfo("Song","Artist",200000,"a",false,null),
            new AudioTrackInfo("Song Slowed","Artist",200000,"b",false,null))>=0)throw new AssertionError();
        System.out.println("PCM peak, leveling, stereo offsets, seek reset, variant rejection and simultaneous loads passed");
    }
}
