package edu.netwatch.config;

import edu.netwatch.monitoring.ResponseCachingFilter;
import edu.netwatch.monitoring.ResponseTimeInterceptor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(buildTimingInterceptor())
                .addPathPatterns("/**");
    }

    @Bean
    public FilterRegistrationBean<ResponseCachingFilter> responseCachingFilter() {
        return createCachingFilterRegistration();
    }

    private ResponseTimeInterceptor buildTimingInterceptor() {
        return new ResponseTimeInterceptor();
    }

    private FilterRegistrationBean<ResponseCachingFilter> createCachingFilterRegistration() {
        FilterRegistrationBean<ResponseCachingFilter> registration =
                new FilterRegistrationBean<>(new ResponseCachingFilter());
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.LOWEST_PRECEDENCE);
        return registration;
    }
}