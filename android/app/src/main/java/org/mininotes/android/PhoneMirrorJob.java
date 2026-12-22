// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import java.util.List;

/**
 * The look at what is kept on this phone while Mininotes is closed (the owner, 2026-12-22, answer b: every 15 minutes,
 * Android's shortest; decision 380). Android cannot say when a folder picked with its folder picker changes, so a file saved
 * there by another app is taken in by this look. Planned only while something is kept on this phone, and done in Android's
 * own job, with no wake lock of Mininotes' own.
 *
 * <p>Never while the notebook is locked or encrypted and not opened: then it is left, and the next look or the app's own
 * opening does it. Not while Mininotes is in front either, which looks by itself. What the look took in goes the way the
 * app sends it, from here, where the node is up (the listening service keeps it up for a phone paired with another); where
 * it is not, it is kept and goes at the next round, as anything written while the node is down does.
 */
public final class PhoneMirrorJob extends JobService {
    private static final int JOB=4403;
    /** Android's shortest period for a job that repeats. */
    static final long EVERY=15L*60_000L;

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(()->{
            try{look(this);}catch(RuntimeException failed){android.util.Log.w("Mininotes/Mirror","the look while closed failed: "+failed.getClass().getSimpleName());}
            jobFinished(params,false);
        },"mininotes-mirror").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){return true;}

    /** Planned while anything is kept on this phone, taken off when nothing is. */
    static void plan(Context c,boolean keeps) {
        JobScheduler jobs=c.getSystemService(JobScheduler.class);
        if(jobs==null)return;
        if(!keeps){jobs.cancel(JOB);return;}
        if(jobs.getPendingJob(JOB)!=null)return;
        try{jobs.schedule(new JobInfo.Builder(JOB,new ComponentName(c,PhoneMirrorJob.class)).setPeriodic(EVERY).setPersisted(true).build());}
        catch(RuntimeException refused){/* planned again when the app next looks */}
    }

    /** One look, as the app takes one, and what it did sent. Blocking. */
    static void look(Context c) {
        Context app=c.getApplicationContext();
        if(PhoneMirror.inFront||PhoneLock.busy||!PhoneLock.open(app)){android.util.Log.i("Mininotes/Mirror","the look while closed: left for now");return;}
        NoteStore store;
        try{store=NoteStore.of(app);}catch(IllegalStateException locked){return;}
        FolderMirror mirror=PhoneMirror.shared(app);
        List<FolderMirror.Change> changes;
        synchronized(PhoneMirror.LOOKING) {
            mirror.refreshStates();
            if(!mirror.keepsAnything()){plan(app,false);return;}
            changes=mirror.pass();
        }
        android.util.Log.i("Mininotes/Mirror","the look while closed: "+changes.size()+" change(s)");
        if(!Node.running())return;
        Keys keys=Keys.of(app);
        for(FolderMirror.Change one:changes) {
            try {
                FolderMirror.Link l=mirror.kept(one.id());
                switch(one.did()) {
                    case TOOK_IN,ADDED->Post.changed(app,store,keys,NoteStore.Branch.Kind.PAGE,one.id());
                    case FILE_ADDED,FILE_TAKEN->Post.fileChanged(app,store,keys,one.id());
                    case DELETED->{if(l!=null&&l.file()){NoteStore.Held f=store.file(one.id());if(f!=null)Post.filesChanged(app,store,keys,f.note);}}
                    default->{}
                }
            } catch(Exception notNow){android.util.Log.i("Mininotes/Mirror","kept for the next round: "+notNow.getClass().getSimpleName());}
        }
        // A note or a folder deleted from the folder goes on the mirrors card, where it changed.
        Post.sendMirrors(app,store,keys);
    }
}
