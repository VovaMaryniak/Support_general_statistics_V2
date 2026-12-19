package ua.supportstats.web;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/** JSON для вбудовування в сторінку (безпечно всередині <script>). */
@Component
public class JsonData {
    private final JsonMapper mapper = JsonMapper.builder().build();

    public String of(Object value) {
        return mapper.writeValueAsString(value).replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026");
    }
}
