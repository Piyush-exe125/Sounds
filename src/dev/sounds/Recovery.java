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
    static boolean login(Throwable ex){
        StringBuilder msg=new StringBuilder();
        for(int i=0;ex!=null&&i<10;i++,ex=ex.getCause())msg.append(ex.toString());
        String text=msg.toString().toLowerCase(Locale.ROOT);
        return text.contains("requires login")||text.contains("sign in")||text.contains("login_required");
    }
    public void process(LocalAudioTrackExecutor executor)throws Exception {
        run(new Attempt(){
            public boolean started(){return executor.getAudioBuffer().hasReceivedFrames()||executor.getPosition()>0;}
            public void play(InternalAudioTrack track)throws Exception {
                track.setUserData(getUserData());
                processDelegate(track,executor);
                if(!started()&&!Thread.currentThread().isInterrupted()&&executor.getState()!=AudioTrackState.STOPPING)
                    throw new java.io.IOException("Provider ended before the first audio frame");
            }
        });
    }
    interface Attempt {
        boolean started();
        void play(InternalAudioTrack track)throws Exception;
    }
    void run(Attempt attempt)throws Exception {
        var tried=new HashSet<String>();
        String first=primary.getSourceManager().getSourceName();
        Exception original=null;
        InternalAudioTrack current=primary;
        for(int n=0;n<3;n++){
            String name=current.getSourceManager().getSourceName();
            tried.add(name);
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            if(n==0&&!core.cooling(first)||n>0){
                core.attempts.computeIfAbsent(name,k->new java.util.concurrent.atomic.LongAdder()).increment();
                try{
                    attempt.play(current);
                    core.success(name);
                    return;
                }catch(Exception e){
                    if(cancelled(e)||attempt.started()||getInfo().isStream)throw e;
                    core.failed(name,login(e));
                    if(original==null)original=e;
                }
            }
            if(n==2)break;
            var next=originalInfo==null?core.alternative(getInfo(),tried):core.alternative(originalInfo,tried,true);
            if(next==null){
                // Always try the requested track if no replacement was available during cooldown.
                if(original==null){attempt.play(primary);core.success(first);return;}
                break;
            }
            if(originalInfo!=null)Mirror.log.info("Mirror retry provider={}",next.getSourceManager().getSourceName());
            current=next;
            core.retries.increment();
        }
        throw original;
    }
}
