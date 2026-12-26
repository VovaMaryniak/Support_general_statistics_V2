package ua.supportstats.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** «Інструкції» — детальний посібник зі скриншотами для нових менеджерів технічної підтримки. */
@Controller
public class GuideController {
    @GetMapping("/guide")
    public String guide() {
        return "guide/index";
    }
}
