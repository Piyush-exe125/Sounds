package dev.sounds;
import java.util.*;
import java.nio.file.*;
import java.net.URI;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class Routes {
    static final Map<String,String> prefixes=Map.ofEntries(
      Map.entry("yt","ytsearch"), Map.entry("ytm","ytmsearch"), Map.entry("myt","ytmsearch"),
      Map.entry("sc","scsearch"),Map.entry("sp","spsearch"),Map.entry("apple","amsearch"),
      Map.entry("jio","jssearch"),Map.entry("gaana","gnsearch"),Map.entry("amazon","amzsearch"),
      Map.entry("pandora","pdsearch"),Map.entry("deezer","dzsearch"),Map.entry("tidal","tdsearch"),
      Map.entry("qobuz","qbsearch"),Map.entry("yandex","ymsearch"),Map.entry("vk","vksearch"));
    final Map<String,String> library=new LinkedHashMap<>();
    Routes(){
        String filename=System.getenv("SOUNDS_CATALOG");
        if(filename==null||filename.isBlank())return;
        try(var lines=Files.lines(Path.of(filename),StandardCharsets.UTF_8)){
            lines.limit(5000).filter(l->!l.isBlank()&&!l.startsWith("#")).forEach(line->{
                String[] parts=line.split("\\t",2);
                if(parts.length==2 && parts[0].matches("[a-z0-9_-]{1,60}") && https(parts[1]))
                    library.put(parts[0],parts[1]);
            });
        }catch(IOException e){throw new IllegalArgumentException("Check SOUNDS_CATALOG file",e);}
    }
    static boolean https(String url){
        try{
            URI uri=URI.create(url);
            return "https".equals(uri.getScheme())&&uri.getHost()!=null&&uri.getUserInfo()==null;
        }catch(IllegalArgumentException e){return false;}
    }
    String resolve(String raw){
        int split=raw.indexOf(':');
        if(split<1)return null;
        String k=raw.substring(0,split).toLowerCase(Locale.ROOT);
        String q=raw.substring(split+1).strip();
        if(q.isEmpty())return "";
        if(k.equals("catalog"))return library.getOrDefault(q,"");
        String prefix=prefixes.get(k);
        if(prefix!=null)return prefix+":"+q;
        return null;
    }
}
