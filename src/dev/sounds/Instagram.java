package dev.sounds;

import com.sedmelluq.discord.lavaplayer.track.*;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import com.sedmelluq.discord.lavaplayer.container.mpeg.MpegAudioTrack;
import com.sedmelluq.discord.lavaplayer.source.local.LocalSeekableInputStream;
import java.net.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.Semaphore;
import org.jsoup.Jsoup;

class Instagram extends DelegatedAudioTrack {
    static final String CODEC="sounds-instagram-v1";
    static final Semaphore slots=new Semaphore(4);
    final Sounds core;
    Instagram(Sounds core,AudioTrackInfo info){super(info);this.core=core;}
    public Sounds getSourceManager(){return core;}
    protected AudioTrack makeShallowClone(){return new Instagram(core,getInfo());}
    static String page(String url){
        if(url==null||url.length()>2048)return null;
        try{
            var u=URI.create(url);
            if(!"https".equals(u.getScheme())||!("instagram.com".equalsIgnoreCase(u.getRawAuthority())||
               "www.instagram.com".equalsIgnoreCase(u.getRawAuthority())))return null;
            var p=u.getRawPath();
            if(!p.matches("/(reel|reels|p|tv)/[a-zA-Z0-9_-]{5,40}/?"))return null;
            return "https://www.instagram.com"+p.replaceFirst("^/reels/","/reel/").replaceFirst("/?$","/");
        }catch(IllegalArgumentException ex){return null;}
    }
    static URI video(String html){
        var doc=Jsoup.parse(html);
        for(var tag:doc.select("meta[property=og:video:secure_url],meta[property=og:video],meta[property=og:video:url]")){
            try{
                URI u=URI.create(tag.attr("content"));
                if("https".equals(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null&&u.getPort()==-1&&
                   (u.getHost().endsWith(".cdninstagram.com")||u.getHost().endsWith(".fbcdn.net")))return u;
            }catch(IllegalArgumentException ignored){}
        }
        return null;
    }
    static void fetch(URI u,OutputStream out,int limit,boolean media)throws IOException{
        var c=(HttpURLConnection)u.toURL().openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(3000);c.setReadTimeout(5000);
        long deadline=System.nanoTime()+(media?20L:6L)*1000000000L;
        try{
            if(c.getResponseCode()!=200||c.getContentLengthLong()>limit)throw new IOException("Instagram response unavailable or too large");
            if(media&&!"video/mp4".equalsIgnoreCase(String.valueOf(c.getContentType()).split(";")[0]))
                throw new IOException("Expected a public MP4");
            try(var in=c.getInputStream()){
                byte[] buf=new byte[32768];
                for(int n;(n=in.read(buf))!=-1;){
                    if((limit-=n)<0||System.nanoTime()>deadline||Thread.currentThread().isInterrupted())
                        throw new IOException("Instagram download interrupted or limit exceeded");
                    out.write(buf,0,n);
                }
            }
        }finally{c.disconnect();}
    }
    static String metadata(String url)throws IOException{
        var out=new ByteArrayOutputStream();
        fetch(URI.create(url),out,2097152,false);
        return out.toString(java.nio.charset.StandardCharsets.UTF_8);
    }
    static AudioItem load(Sounds core,String url){
        return core.fast.cached("ig:"+url,()->{
            if(!slots.tryAcquire())return null;
            try{
                var html=metadata(url);
                if(video(html)==null)return null;
                var title=Jsoup.parse(html).select("meta[property=og:title]").attr("content");
                if(title.isBlank()||title.length()>250)title="Instagram video";
                return new Instagram(core,new AudioTrackInfo(title,"Instagram",0,url.split("/")[4],false,url));
            }catch(IOException ex){return null;}finally{slots.release();}
        });
    }
    public void process(LocalAudioTrackExecutor executor)throws Exception{
        String url=page(getInfo().uri);
        if(!core.instagram||url==null||!slots.tryAcquire())throw new IOException("Instagram unavailable");
        try{
            URI media=video(metadata(url));
            if(media==null)throw new IOException("No public Instagram video");
            Path file=Files.createTempFile("sounds-ig-",".mp4");
            try{
                try(var out=Files.newOutputStream(file)){fetch(media,out,48*1024*1024,true);}
                playFile(file,executor);
            }finally{Files.deleteIfExists(file);}
        }finally{slots.release();}
    }
    void playFile(Path file,LocalAudioTrackExecutor executor)throws Exception{
        try(var stream=new LocalSeekableInputStream(file.toFile())){
            processDelegate(new MpegAudioTrack(getInfo(),stream),executor);
        }
    }
}
