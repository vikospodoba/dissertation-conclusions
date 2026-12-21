package ru.mirea.dissertation.audit.infrastructure;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.mirea.dissertation.audit.application.api.AuditTrail;
@Component
final class LocalAccessAuditFilter extends OncePerRequestFilter {
    private static final Pattern RESOURCE=Pattern.compile("^/api/v1/defenses/([0-9a-fA-F-]{36})(/.*)?$");
    private final AuditTrail audit;
    LocalAccessAuditFilter(AuditTrail audit){this.audit=audit;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        chain.doFilter(request,response);
        var match=RESOURCE.matcher(request.getRequestURI());
        if(response.getStatus()>=400||!match.matches()||request.getRequestURI().endsWith("/audit"))return;
        String path=request.getRequestURI();
        String action=request.getMethod().equals("GET")?(path.endsWith(".docx")?"EXPORT_DOCX":path.endsWith("/original")?"EXPORT_SOURCE":path.endsWith("/image")?"VIEW_SOURCE":"VIEW"):"CHANGE_REQUEST";
        // Body, query string, filenames, quotations and document text are deliberately excluded.
        audit.record(UUID.fromString(match.group(1)),action,"LOCAL_BROWSER",request.getMethod()+" "+path);
    }
}
