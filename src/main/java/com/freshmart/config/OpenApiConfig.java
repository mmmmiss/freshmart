package com.freshmart.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 文档：启动后访问 /swagger-ui.html
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI freshMartOpenAPI() {
        return new OpenAPI().info(new Info()
                .title("社区生鲜预售履约系统 API")
                .version("0.1.0")
                .description("预售 → 截单集单 → 采购 → 到货 → 分拣称重 → 配送自提 → 对账退款")
                .contact(new Contact().name("fresh-mart")));
    }
}
