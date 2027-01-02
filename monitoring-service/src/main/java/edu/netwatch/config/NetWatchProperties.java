package edu.netwatch.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
//اي اعدادات موجودة بملف البروبرتيز او اليامل بتبدا بنيتوتش بيربطها بالاتربيوتس هدول
@ConfigurationProperties(prefix = "netwatch")
public record NetWatchProperties(
        Duration heartbeatTimeout,
        Duration heartbeatCheckInterval,
        double cpuThreshold,
        double memoryThreshold,
        long slowMs,
        int maxBatchSize,
        int maxHistoryLimit,
        int defaultHistoryLimit
) {}
