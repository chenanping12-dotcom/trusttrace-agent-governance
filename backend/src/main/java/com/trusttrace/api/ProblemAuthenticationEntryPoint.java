package com.trusttrace.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.*;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.net.URI;
import java.util.Objects;

@Component
public class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {
    private final ObjectMapper mapper;
    public ProblemAuthenticationEntryPoint(ObjectMapper mapper){this.mapper=mapper;}
    @Override public void commence(HttpServletRequest request,HttpServletResponse response,AuthenticationException exception)throws IOException{
        response.setStatus(401);response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        var problem=org.springframework.http.ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatus.UNAUTHORIZED,"A valid Bearer token is required.");problem.setType(URI.create("about:blank"));problem.setTitle("Unauthorized");problem.setProperty("code","AUTHENTICATION_REQUIRED");problem.setProperty("requestId",Objects.toString(request.getAttribute("requestId"),"unknown"));mapper.writeValue(response.getOutputStream(),problem);
    }
}
