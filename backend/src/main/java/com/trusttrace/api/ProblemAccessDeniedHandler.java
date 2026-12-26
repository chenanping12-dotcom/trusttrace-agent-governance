package com.trusttrace.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.*;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.net.URI;
import java.util.Objects;

@Component
public class ProblemAccessDeniedHandler implements AccessDeniedHandler {
    private final ObjectMapper mapper;
    public ProblemAccessDeniedHandler(ObjectMapper mapper){this.mapper=mapper;}
    @Override public void handle(HttpServletRequest request,HttpServletResponse response,AccessDeniedException exception)throws IOException{
        response.setStatus(403);response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        var problem=org.springframework.http.ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatus.FORBIDDEN,"The authenticated principal lacks the required role.");problem.setType(URI.create("about:blank"));problem.setTitle("Forbidden");problem.setProperty("code","ROLE_REQUIRED");problem.setProperty("requestId",Objects.toString(request.getAttribute("requestId"),"unknown"));mapper.writeValue(response.getOutputStream(),problem);
    }
}
