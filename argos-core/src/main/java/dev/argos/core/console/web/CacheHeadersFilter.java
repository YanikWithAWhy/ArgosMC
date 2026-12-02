package dev.argos.core.console.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * After an update the browser must load the new Console: the page itself is checked with the Core on every visit,
 * while the scripts and styles it names carry a hash in their file name and can be kept permanently.
 */
public class CacheHeadersFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !"GET".equals(request.getMethod()) || path.startsWith("/api/") || path.startsWith("/agent");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        response.setHeader(HttpHeaders.CACHE_CONTROL, path.startsWith("/assets/")
                ? "public, max-age=31536000, immutable" : "no-cache");
        chain.doFilter(request, response);
    }
}
