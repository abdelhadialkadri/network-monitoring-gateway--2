package edu.netwatch.monitoring;

import edu.netwatch.config.NetWatchProperties;
import java.util.concurrent.TimeUnit;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Times Spring bean methods in the service layer and logs the method name and elapsed time
 * only when the call takes longer than {@code netwatch.slow-ms}.
 */
@Aspect
@Component
public class TimingAspect {

    private static final Logger log = LoggerFactory.getLogger(TimingAspect.class);

    private final NetWatchProperties properties;

    public TimingAspect(NetWatchProperties properties) {
        this.properties = properties;
    }

    @Around("execution(* edu.netwatch.service..*(..))")
    public Object logSlowServiceCall(ProceedingJoinPoint joinPoint) throws Throwable {
        long startNanos = System.nanoTime();
        try {
            return joinPoint.proceed();
        } finally {
            long elapsedNanos = System.nanoTime() - startNanos;
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, elapsedNanos));
            long slowMs = properties.slowMs();
            if (elapsedNanos > TimeUnit.MILLISECONDS.toNanos(slowMs)) {
                log.warn("Slow service call {}.{} took {} ms (threshold {} ms)",
                        joinPoint.getSignature().getDeclaringTypeName(),
                        joinPoint.getSignature().getName(),
                        elapsedMillis,
                        slowMs);
            }
        }
    }
}

