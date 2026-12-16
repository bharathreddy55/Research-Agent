package com.researchagent.execution;

/** The worker may no longer perform work or persist results for this run. */
public class RunLeaseLostException extends RuntimeException {
    public RunLeaseLostException(String runId) {
        super("Worker lease lost for run " + runId);
    }
}
