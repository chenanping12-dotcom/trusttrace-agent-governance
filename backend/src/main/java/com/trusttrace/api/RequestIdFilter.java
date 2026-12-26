package com.trusttrace.api;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.UUID;

@Component
public class RequestIdFilter implements Filter {
    public void doFilter(ServletRequest request,ServletResponse response,FilterChain chain)throws IOException,ServletException{
        HttpServletRequest req=(HttpServletRequest)request;HttpServletResponse res=(HttpServletResponse)response;
        String id=req.getHeader("X-Request-Id");if(id==null||id.isBlank()||id.length()>100)id=UUID.randomUUID().toString();
        req.setAttribute("requestId",id);res.setHeader("X-Request-Id",id);chain.doFilter(request,response);
    }
}
