package edu.netwatch.service;

/**
 * Test-only target in the service package so {@code TimingAspect}'s pointcut applies to it.
 */
public class TimingProbe {

    public String work(long sleepMillis) throws InterruptedException {
        if (sleepMillis > 0) {
            Thread.sleep(sleepMillis);
        }
        return "ok";
    }
}

