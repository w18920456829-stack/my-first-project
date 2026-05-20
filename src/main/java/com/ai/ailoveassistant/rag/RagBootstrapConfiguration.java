package com.ai.ailoveassistant.rag;

import com.ai.ailoveassistant.rag.cloud.CloudRagProperties;
import com.ai.ailoveassistant.rag.hybrid.HybridRagProperties;
import com.ai.ailoveassistant.rag.local.LocalRagProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 统一启用本地 / 云 / 混合 RAG 配置绑定。
 */
@Configuration
@EnableConfigurationProperties({
        LocalRagProperties.class,
        CloudRagProperties.class,
        HybridRagProperties.class
})
public class RagBootstrapConfiguration {
}
