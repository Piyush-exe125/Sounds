package dev.sounds;

import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.*;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import java.util.*;
import java.util.concurrent.CancellationException;

final class Recovery extends DelegatedAudioTrack {
    final Sounds core;
    final InternalAudioTrack primary;

    private final AudioTrackInfo originalInfo;
    private boolean youtubeOnly(){return originalInfo==null&&"youtube".equals(primary.getSourceManager().getSourceName());}
    Recovery(Sounds core, InternalAudioTrack primary) {this(core,primary,null);}
    Recovery(Sounds core, InternalAudioTrack primary,AudioTrackInfo originalInfo) {
        super(primary.getInfo());
        this.originalInfo=originalInfo;
        this.core=core;
        this.primary=primary;
    }
    public AudioSourceManager getSourceManager(){return core;}
    protected AudioTrack makeShallowClone(){return new Recovery(core,(InternalAudioTrack)primary.makeClone(),originalInfo);}

    static boolean cancelled(Throwable failure) {
        if(Thread.currentThread().isInterrupted())return true;
        for(int i=0;failure!=null&&i<16;i++,failure=failure.getCause())
            if(failure instanceof InterruptedException || failure instanceof CancellationException)return true;
        return false;
    }
    /**
     * True when the failure came from building the player's filter chain (invalid tremolo, vibrato, timescale values and similar).
     * That is a bot payload problem. No provider, client or mirror can fix it, so it must not penalise them or trigger retries.
     * youtube-source attaches per-client failures as suppressed exceptions, so those are inspected too.
     */
    static boolean filterFailure(Throwable error){return filterCause(error,0)!=null;}
    private static Throwable filterCause(Throwable error,int depth){
        for(int i=0;error!=null&&i<16&&depth<4;i++,error=error.getCause()){
            for(var frame:error.getStackTrace()){
                String type=frame.getClassName(),method=frame.getMethodName();
                if(type.endsWith(".UserProvidedAudioFilters")&&(method.equals("<init>")||method.equals("buildFragment")))return error;
                if(type.startsWith("lavalink.server.player.filters.")&&(method.equals("build")||method.equals("buildChain")))return error;
            }
            for(Throwable extra:error.getSuppressed()){
                Throwable found=filterCause(extra,depth+1);
                if(found!=null)return found;
            }
        }
        return null;
    }
    static com.sedmelluq.discord.lavaplayer.tools.FriendlyException filterError(Throwable error){
        Throwable cause=filterCause(error,0);
        String name="unknown";
        if(cause!=null)for(var frame:cause.getStackTrace()){
            String type=frame.getClassName();
            int at=type.indexOf("lavadsp.");
            if(at>=0){
                String rest=type.substring(at+8);
                int end=rest.indexOf('.');
                if(end>0){name=rest.substring(0,end);break;}
            }
        }
        String detail=cause==null||cause.getMessage()==null?"":": "+cause.getMessage();
        return new com.sedmelluq.discord.lavaplayer.tools.FriendlyException(
            "Invalid player filter ("+name+")"+detail+". Fix the filters sent in the player update; no provider can fix this.",
            com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.COMMON,error);
    }
    static boolean login(Throwable ex){
        StringBuilder msg=new StringBuilder();
        for(int i=0;ex!=null&&i<10;i++,ex=ex.getCause())msg.append(ex.toString());
        String text=msg.toString().toLowerCase(Locale.ROOT);
        return text.contains("requires login")||text.contains("sign in")||text.contains("login_required");
    }
    static final java.util.regex.Pattern TEMPORARY=java.util.regex.Pattern.compile(
        "(?:http(?:/1[.]1)?|status(?: code)?(?: for [a-z ]+)?|response code)[: =]+(?:502|503|504)\\b");
    static boolean interruptedStream(Throwable error){
        if(filterFailure(error))return false;
        for(int i=0;error!=null&&i<12;i++,error=error.getCause()){
            if(error instanceof java.io.EOFException || error instanceof java.net.SocketException ||
               error instanceof java.net.SocketTimeoutException)return true;
            String detail=error.toString().toLowerCase(Locale.ROOT);
            if(TEMPORARY.matcher(detail).find()||detail.contains("decoding the track")||detail.contains("mpegaactrackconsumer")||
               detail.contains("eofexception")||detail.contains("connection reset"))return true;
            for(var frame:error.getStackTrace())
                if(frame.getClassName().endsWith(".MpegAacTrackConsumer"))return true;
        }
        return false;
    }
    public void process(LocalAudioTrackExecutor executor)throws Exception {
        run(new Attempt(){
            public boolean started(){return executor.getAudioBuffer().hasReceivedFrames()||executor.getPosition()>0;}
            public boolean stopping(){return executor.getState()==AudioTrackState.STOPPING;}
            public long position(){return executor.getPosition();}
            public void seek(long ms){
                executor.getAudioBuffer().clear();
                executor.setPosition(ms);
            }
            public void play(InternalAudioTrack track)throws Exception {
                track.setUserData(getUserData());
                Meter meter=executor.getAudioBuffer() instanceof Meter m?m:null;
                boolean youtube="youtube".equals(track.getSourceManager().getSourceName());
                if(meter!=null)meter.begin(track.getSourceManager().getSourceName());
                if(youtube){
                    core.engine.begin();
                    if(meter!=null)meter.onFirstFrame=core.engine::firstFrame;
                }
                try{
                    java.util.concurrent.Future<?> warm=null;
                    if(!youtubeOnly()&&core.autoRecovery&&core.stability.warm&&core.stability.retries>0&&core.fast.enabled&&
                       core.fast.parallel&&!getInfo().isStream&&!started()&&"youtube".equals(track.getSourceManager().getSourceName())){
                        var wanted=originalInfo==null?getInfo():originalInfo;
                        warm=core.fast.warm(()->!started()&&!stopping(),()->{
                            core.stability.warmed.increment();
                            Backup.select(core,wanted,Set.of("youtube"),originalInfo!=null,false,false);
                        });
                    }
                    try{processDelegate(core.engine.route(track),executor);}
                    finally{if(warm!=null)warm.cancel(false);}
                    // A seek or a previous delegate can leave the executor marked started.
                    if((meter==null?!started():meter.waitingForFrame())&&!stopping()&&!Thread.currentThread().isInterrupted()){
                        core.stability.emptyAttempts.increment();
                        throw new java.io.IOException("Provider ended without audio frames on this attempt");
                    }
                }catch(Exception ex){
                    boolean blame=!cancelled(ex)&&!stopping()&&!filterFailure(ex);
                    if(youtube)core.engine.finish(blame);
                    if(meter!=null)meter.finish(blame);
                    throw ex;
                }finally{
                    if(youtube)core.engine.finish(false);
                    if(meter!=null)meter.finish(!stopping()&&!Thread.currentThread().isInterrupted());
                }

            }
        });
    }
    interface Attempt {
        boolean started();
        default boolean stopping(){return false;}
        default long position(){return -1;}
        default void seek(long ms){throw new UnsupportedOperationException();}
        void play(InternalAudioTrack track)throws Exception;
    }
    void run(Attempt attempt)throws Exception {
        if(!core.autoRecovery){attempt.play(primary);return;}
        var tried=new HashSet<String>();
        if(originalInfo!=null&&originalInfo.uri!=null&&Sounds.youtubeUrl(originalInfo.uri))tried.add("youtube");
        String first=primary.getSourceManager().getSourceName();
        Exception original=null;
        InternalAudioTrack current=primary;
        boolean resume=false, reopened=false;
        for(int n=0;n<=core.stability.retries;n++){
            String name=current.getSourceManager().getSourceName();
            tried.add(name);
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            if(attempt.stopping())return;
            if(youtubeOnly()||reopened||n>0||core.stability.retries==0||!core.coolingTrack(first,primary.getIdentifier())){
                core.attempts.computeIfAbsent(name,k->new java.util.concurrent.atomic.LongAdder()).increment();
                try{
                    attempt.play(current);
                    core.success(name,current.getIdentifier());
                    return;
                }catch(Exception e){
                    if(cancelled(e)||attempt.stopping()||getInfo().isStream)throw e;
                    if(filterFailure(e)){
                        // Not a provider fault: no retry, no mirror search, no cooldown, no client penalty.
                        core.stability.filterErrors.increment();
                        var friendly=filterError(e);
                        Mirror.log.warn("Sounds stopped recovery: {}",friendly.getMessage());
                        throw friendly;
                    }
                    if(name.equals("youtube"))core.stability.note(e);
                    resume=attempt.started();
                    if(resume&&(!core.midTrackRecovery||!primary.isSeekable()||attempt.position()<0||getInfo().length<=0||
                            attempt.position()>=getInfo().length-3000))throw e;
                    // A fresh delegate reloads formats for the identical recording.
                    // Keep the mirror budget intact and never loop on login-only errors.
                    if(core.stability.refresh&&!reopened&&name.equals("youtube")&&primary.isSeekable()&&
                       ((resume&&attempt.position()>0&&interruptedStream(e))||
                        (!resume&&!login(e)&&interruptedStream(e)))){

                        reopened=true;
                        AudioTrack fresh=null;
                        try{fresh=current.makeClone();}catch(RuntimeException cloneError){
                            if(cancelled(cloneError))throw cloneError;
                            e.addSuppressed(cloneError);
                        }
                        if(fresh instanceof InternalAudioTrack replacement && fresh!=current && fresh.isSeekable()
                                && Objects.equals(current.getIdentifier(),fresh.getIdentifier())){
                            long point=resume?attempt.position():0;
                            if(attempt.stopping()||Thread.currentThread().isInterrupted())throw e;
                            if(resume)attempt.seek(point);
                            core.stability.reopens.increment();
                            Mirror.log.info("Sounds reopening YouTube stream once resumeMs={}",point);
                            current=replacement;
                            core.retries.increment();
                            n--;
                            continue;
                        }
                    }
                    core.failed(name,login(e),current.getIdentifier());
                    if(original==null)original=e;
                }
            }
            if(youtubeOnly()||n==core.stability.retries)break;
            var next=Backup.select(core,originalInfo==null?getInfo():originalInfo,tried,originalInfo!=null,resume);
            if(Thread.currentThread().isInterrupted()||attempt.stopping())throw new InterruptedException();
            if(next==null){
                core.stability.misses.increment();
                Mirror.log.info("Sounds recovery no match providersTried={} resume={}",tried,resume);
                if(original==null){
                    // A cooldown can be specific to another video. Account for this probe, too.
                    core.attempts.computeIfAbsent(first,k->new java.util.concurrent.atomic.LongAdder()).increment();
                    try{attempt.play(primary);core.success(first,primary.getIdentifier());return;}
                    catch(Exception e){
                        if(cancelled(e)||attempt.stopping()||attempt.started()||getInfo().isStream)throw e;
                        if(filterFailure(e))throw filterError(e);
                        core.failed(first,login(e),primary.getIdentifier());
                        throw e;
                    }
                }
                break;
            }
            long point=attempt.position();
            if(resume){
                if(point<0||point>=next.getInfo().length-1000)throw original;
                attempt.seek(point);
            }
            Mirror.log.info("Sounds recovery from={} to={} resumeMs={}",name,next.getSourceManager().getSourceName(),resume?point:0);
            current=next;
            core.retries.increment();
        }
        throw original;
    }
}
