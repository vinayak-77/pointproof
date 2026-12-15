package com.pointproof.core.job;

/** Called inside the transaction that moves a job to succeeded or failed. */
public interface JobFinishedListener {

    void onJobFinished(Job job);
}
