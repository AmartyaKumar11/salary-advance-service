package com.example.salaryadvance.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Thin helpers over the auth endpoints; every call states its client IP because lockout is per IP. */
public final class AuthApi {

    private AuthApi() {
    }

    public static ResultActions login(MockMvc mvc, String email, String password, String ip) throws Exception {
        return json(mvc, "/api/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(email, password), ip);
    }

    public static ResultActions refresh(MockMvc mvc, String refreshToken, String ip) throws Exception {
        return json(mvc, "/api/auth/refresh", """
                {"refreshToken":"%s"}""".formatted(refreshToken), ip);
    }

    public static ResultActions logout(MockMvc mvc, String refreshToken, String ip) throws Exception {
        return json(mvc, "/api/auth/logout", """
                {"refreshToken":"%s"}""".formatted(refreshToken), ip);
    }

    public static ResultActions json(MockMvc mvc, String path, String body, String ip) throws Exception {
        return mvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                }));
    }

    public static String field(ResultActions result, String jsonPath) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath);
    }
}
