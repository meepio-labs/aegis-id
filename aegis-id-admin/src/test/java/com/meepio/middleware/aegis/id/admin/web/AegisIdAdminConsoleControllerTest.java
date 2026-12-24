package com.meepio.middleware.aegis.id.admin.web;

import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理后台 Web UI 控制器测试。
 *
 * <p>验证控制台入口只返回静态 HTML，不依赖模板引擎，也不在页面层执行
 * 任何认证、授权或业务逻辑。API 的安全行为由各 API 控制器测试覆盖。</p>
 */
public class AegisIdAdminConsoleControllerTest {

    @Test
    public void shouldServeConsolePage() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new AegisIdAdminConsoleController())
                .build();

        mockMvc.perform(get("/console"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("Aegis ID Admin Console")))
                .andExpect(content().string(containsString("view-report-export")))
                .andExpect(content().string(containsString(
                        "observation-notify-event")))
                .andExpect(content().string(containsString(
                        "notify-observation-alert")))
                .andExpect(content().string(containsString(
                        "load-observation-trend")))
                .andExpect(content().string(containsString("trend-chart")));
    }

    /**
     * 兼容尾部斜杠访问，避免网关或浏览器自动补斜杠后返回 404。
     */
    @Test
    public void shouldServeConsolePageWithTrailingSlash() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new AegisIdAdminConsoleController())
                .build();

        mockMvc.perform(get("/console/"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
    }
}
