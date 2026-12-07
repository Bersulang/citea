package com.zyh.kbqa.document;

import com.zyh.kbqa.config.IngestProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Slf4j
@Configuration
public class IngestConfig {

    /** 入库线程池：并发数不宜过大，避免触发嵌入接口限流（INGEST_THREADS）。 */
    @Bean
    ThreadPoolTaskExecutor ingestExecutor(IngestProperties props) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(props.threads());
        executor.setMaxPoolSize(props.threads());
        executor.setQueueCapacity(props.queueCapacity());
        executor.setThreadNamePrefix("ingest-");
        executor.initialize();
        return executor;
    }

    /** 启动时把上次未完成的入库任务标记为失败，避免一直显示“处理中”。 */
    @Bean
    ApplicationRunner failInterruptedIngest(DocumentMapper documentMapper) {
        return args -> {
            int n = documentMapper.failInterrupted();
            if (n > 0) {
                log.warn("{} 个文档的入库任务因服务重启中断，已标记为失败", n);
            }
        };
    }
}
