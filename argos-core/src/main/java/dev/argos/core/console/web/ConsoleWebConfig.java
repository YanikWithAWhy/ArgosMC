package dev.argos.core.console.web;

import dev.argos.core.CoreProperties;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.ConsoleErrors;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Filters and helpers of the Console API. Controllers declare a {@link ConsoleUser} parameter to get the caller. */
@Configuration(proxyBeanMethods = false)
class ConsoleWebConfig implements WebMvcConfigurer {

    @Bean
    FilterRegistrationBean<SecurityHeadersFilter> securityHeadersFilter(CoreProperties properties) {
        FilterRegistrationBean<SecurityHeadersFilter> registration =
                new FilterRegistrationBean<>(new SecurityHeadersFilter(properties.console().secure()));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    FilterRegistrationBean<ConsoleRequestFilter> consoleRequestFilter(ConsoleAuth auth, SessionCookie cookie) {
        FilterRegistrationBean<ConsoleRequestFilter> registration =
                new FilterRegistrationBean<>(new ConsoleRequestFilter(auth, cookie));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.addUrlPatterns("/api/*");
        return registration;
    }

    @Bean
    FilterRegistrationBean<CacheHeadersFilter> cacheHeadersFilter() {
        FilterRegistrationBean<CacheHeadersFilter> registration = new FilterRegistrationBean<>(new CacheHeadersFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 15);
        return registration;
    }

    @Bean
    FilterRegistrationBean<SpaFallbackFilter> spaFallbackFilter() {
        FilterRegistrationBean<SpaFallbackFilter> registration = new FilterRegistrationBean<>(new SpaFallbackFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        return registration;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.getParameterType() == ConsoleUser.class;
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                    NativeWebRequest request, WebDataBinderFactory binderFactory) {
                HttpServletRequest servletRequest = request.getNativeRequest(HttpServletRequest.class);
                Object user = servletRequest == null ? null : servletRequest.getAttribute(ConsoleRequestFilter.USER_ATTRIBUTE);
                if (user == null) {
                    throw new RequestException(ConsoleErrors.UNAUTHENTICATED, "Please log in");
                }
                return user;
            }
        });
    }
}
