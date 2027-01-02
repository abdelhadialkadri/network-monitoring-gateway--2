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
//بيضيف ريسبونس تايم انسبتورز عالريجيستري مع ربطو بكل مسارات الام في سي
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(buildTimingInterceptor())
                .addPathPatterns("/**");
    }
//منعرف الفلتر تبع الكاش كبين لحتى يتركب عالسيرفر وقت الاقلاع
    @Bean
    public FilterRegistrationBean<ResponseCachingFilter> responseCachingFilter() {
        return createCachingFilterRegistration();
    }

    private ResponseTimeInterceptor buildTimingInterceptor() {
     //هاد هو المسؤول عن قياس زمن الاستجابة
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