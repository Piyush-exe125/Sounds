package dev.sounds;

import com.sedmelluq.discord.lavaplayer.track.*;
import java.util.*;
import java.util.regex.Pattern;

final class Backup {
    private static final Pattern LABEL=Pattern.compile("(?iu)\\s*[\\[(](?:official|full video|lyric|audio|video|visuali[sz]er|4k|hd)[^\\])]*[\\])]");
    static String title(String input){
        String t=LABEL.matcher(input).replaceAll(" ").split("\\s+[|•]\\s+",2)[0].strip();
        t=t.replaceAll("(?iu)\\s+(?:official (?:music )?video|full video song|lyrical video|official audio)$","").strip();
        return t.isBlank()?input:t;
    }
    static String credited(String raw){
        String[] parts=raw.split("[|•]",3);
        if(parts.length<2)return "";
        String[] names=parts[1].strip().split("(?iu)\\s+(?:feat(?:uring)?[.]?|ft[.]?|x|&|with)\\s+|,\\s*");
        if(names[0].isBlank()||names[0].length()>55)return "";
        return names[0].strip();
    }
    record Match(InternalAudioTrack track,int points){}
    static InternalAudioTrack select(Sounds core,AudioTrackInfo wanted,Set<String> tried,boolean mirror,boolean resume){
        return select(core,wanted,tried,mirror,resume,true);
    }
    static InternalAudioTrack select(Sounds core,AudioTrackInfo wanted,Set<String> tried,boolean mirror,boolean resume,boolean report){
        String full=mirror?Mirror.clean(wanted.title):title(wanted.title);
        if(Sounds.words(full).isEmpty())return null;
        String artist=Objects.toString(wanted.author,"").replaceAll("(?i) - topic$","").strip();
        var queries=new LinkedHashSet<String>();
        String credit=mirror?"":credited(wanted.title);
        if(!credit.isBlank())queries.add(full+" "+credit);
        queries.add(mirror?Mirror.query(wanted):(full+" "+artist).strip());
        queries.add(full);
        String shortName=full.split("\\s+(?:-|–|:)\\s+",2)[0].strip();
        if(!shortName.isBlank())queries.add(shortName);
        if(!mirror){
            String[] pair=full.split("\\s+[-–—:]\\s+",2);
            if(pair.length==2)queries.add(pair[1].strip());
        }
        var registered=new HashSet<String>();
        for(var source:core.manager.getSourceManagers())registered.add(source.getSourceName());
        var counts=new java.util.concurrent.ConcurrentHashMap<String,Integer>();
        var order=core.recovery.stream().filter(p->registered.contains(Sounds.engines.get(p))).filter(p->!tried.contains(Sounds.engines.get(p))&&!core.cooling(Sounds.engines.get(p)))
            .sorted(Comparator.comparingInt(p->core.stability.penalty(Sounds.engines.get(p))+core.meter.penalty(Sounds.engines.get(p)))).toList();
        var jobs=new ArrayList<String>();
        for(String q:queries)for(String engine:order)jobs.add(engine+":"+q);
        Match match=core.fast.first(jobs,70,job->{
            int split=job.indexOf(':');
            String prefix=job.substring(0,split);
            String query=job.substring(split+1);
            String engine=Sounds.engines.get(prefix);
            if(Thread.currentThread().isInterrupted())return null;
            counts.putIfAbsent(engine,-1);
            var item=core.lookup(core.manager,prefix,query);
            counts.compute(engine,(k,v)->Math.max(0,v)+Sounds.tracks(item).size());
            if(Mirror.log.isDebugEnabled())Mirror.log.debug("Backup lookup {} returned {} results",prefix,Sounds.tracks(item).size());
            InternalAudioTrack best=null;
            int high=59;
            for(var candidate:Sounds.tracks(item).stream().limit(12).toList()){
                if(!(candidate instanceof InternalAudioTrack t)||t instanceof Recovery||t instanceof Mirror||
                   t.getSourceManager()==null||!engine.equals(t.getSourceManager().getSourceName()))continue;
                var i=t.getInfo();
                if(i.isStream||i.title==null||i.title.isBlank()||Mirror.preview(wanted,i))continue;
                if(core.stability.strict&&Stability.variant(wanted.title,i.title))continue;
                long delta=Math.abs(wanted.length-i.length);
                if(resume&&(!t.isSeekable()||i.length<=0||wanted.length<=0||delta>3000))continue;
                if(wanted.length>0&&i.length>0&&delta>15000)continue;
                int points=mirror?Mirror.rank(wanted,i):rank(full,artist,wanted,i,resume);
                if(Mirror.log.isDebugEnabled())Mirror.log.debug("Backup candidate engine={} points={} lengthDeltaMs={} title='{}'",engine,points,delta,i.title);
                if(points>=60&&points<200&&wanted.length>0&&i.length>0)
                    points+=delta<=2000?12:delta<=4000?6:0;
                if(points>high){high=points;best=t;}
            }
            return best==null?null:new Match(best,high);
        },Match::points,200,core.stability.budget,160);
        if(report&&match==null&&!Thread.currentThread().isInterrupted())
            Mirror.log.info("Backup no match eligible={} resultsBySource={} (-1 pending) registered={}",order,counts,registered);
        return match==null?null:match.track();
    }
    static int rank(String title,String artist,AudioTrackInfo want,AudioTrackInfo got,boolean resume){
        if(Mirror.validIsrc(want.isrc)&&Mirror.validIsrc(got.isrc))return want.isrc.equalsIgnoreCase(got.isrc)?200:-1;
        var tokens=Sounds.words(title);
        var found=Sounds.words(got.title);
        for(String variant:List.of("cover","remix","slowed","reverb","karaoke","live","sped","instrumental","nightcore","lofi"))
            if(found.contains(variant)&&!tokens.contains(variant))return -1;
        // Accept a split artist/title only when the other provider confirms both fields.
        String[] pair=title.split("\\s+[-–—:]\\s+",2);
        if(pair.length==2&&want.length>0&&got.length>0&&Math.abs(want.length-got.length)<=(resume?3000:15000)){
            var author=Sounds.words(Objects.toString(got.author,""));
            for(int i=0;i<2;i++){
                var name=Sounds.words(pair[i]);
                if(!name.isEmpty()&&name.equals(author)&&!found.isEmpty()&&found.equals(Sounds.words(pair[1-i])))return 125;
            }
        }
        var performer=Sounds.words(artist);
        performer.removeAll(Set.of("official","music","records","topic","channel","the"));
        boolean sameArtist=!performer.isEmpty()&&Sounds.words(got.title+" "+got.author).containsAll(performer);
        var credit=Sounds.words(credited(want.title));
        boolean creditedArtist=!credit.isEmpty()&&Sounds.words(Objects.toString(got.author,"")).containsAll(credit);
        if(creditedArtist&&!sameArtist&&!tokens.equals(found))return -1;
        if(!credit.isEmpty()&&!creditedArtist&&!sameArtist&&credit.size()>=2)return -1;
        if(creditedArtist)sameArtist=true;
        if(resume&&!sameArtist)return -1;
        var all=Sounds.words(got.title+" "+got.author);
        if(Collections.disjoint(found,tokens))return -1;
        boolean exact=tokens.equals(found);
        if(!exact&&!sameArtist&&!all.containsAll(tokens))return -1;
        if(!exact&&!sameArtist&&tokens.size()<2)return -1;
        if(!sameArtist&&(want.length<=0||got.length<=0||Math.abs(want.length-got.length)>4000))return -1;
        int similarity=Sounds.score(title,got.title,got.author,0,0);
        if(similarity<(resume?90:70))return -1;
        return similarity+(sameArtist?20:0)+(exact?10:0);
    }
}
