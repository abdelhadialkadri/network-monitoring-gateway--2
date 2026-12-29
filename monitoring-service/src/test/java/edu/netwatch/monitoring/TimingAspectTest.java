package edu.netwatch.monitoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.service.TimingProbe;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class TimingAspectTest {

    private TimingProbe proxyWithSlowThreshold(long slowMs) {
        NetWatchProperties properties = new NetWatchProperties(
                Duration.ofSeconds(15),
                Duration.ofSeconds(5),
                90.0,
                90.0,
                slowMs,
                100,
                1000,
                100
        );
        AspectJProxyFactory factory = new AspectJProxyFactory(new TimingProbe());
        factory.setProxyTargetClass(true);
        factory.addAspect(new TimingAspect(properties));
        return factory.getProxy();
    }

    @Test
    void slowServiceCallIsLoggedWithMethodAndElapsedTime(CapturedOutput output) throws Exception {
        TimingProbe probe = proxyWithSlowThreshold(1L);

        assertEquals("ok", probe.work(10L));

        assertTrue(output.getOut().contains("Slow service call"));
        assertTrue(output.getOut().contains("TimingProbe.work"));
        assertTrue(output.getOut().contains("ms"));
    }

    @Test
    void fastServiceCallBelowThresholdIsNotLogged(CapturedOutput output) throws Exception {
        TimingProbe probe = proxyWithSlowThreshold(60_000L);

        assertEquals("ok", probe.work(0L));

        assertFalse(output.getOut().contains("Slow service call"));
    }
}

