package edu.netwatch.config;

import edu.netwatch.monitoring.ResponseCachingFilter;
import edu.netwatch.monitoring.ResponseTimeInterceptor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers Student B's HTTP timing interceptor and its response-buffering helper filter.
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ResponseTimeInterceptor()).addPathPatterns("/**");
    }

    /**
     * Runs after Spring Security (order -100) and before the DispatcherServlet. Caching the
     * response body lets the interceptor add {@code X-Response-Time} before commit.
     */
    @Bean
    public FilterRegistrationBean<ResponseCachingFilter> responseCachingFilter() {
        FilterRegistrationBean<ResponseCachingFilter> registration =
                new FilterRegistrationBean<>(new ResponseCachingFilter());
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.LOWEST_PRECEDENCE);
        return registration;
    }
}

