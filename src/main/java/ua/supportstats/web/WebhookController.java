package ua.supportstats.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import ua.supportstats.integration.ViberService;
import ua.supportstats.integration.WhatsAppService;

/** Вхідні вебхуки месенджерів. Доступні без входу, але кожен запит перевіряється підписом. */
@RestController
@RequestMapping("/webhooks")
public class WebhookController {
    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ViberService viber;
    private final WhatsAppService whatsapp;

    public WebhookController(ViberService viber, WhatsAppService whatsapp) {
        this.viber = viber;
        this.whatsapp = whatsapp;
    }

    @PostMapping("/viber")
    public ResponseEntity<String> viber(@RequestBody(required = false) byte[] body,
                                        @RequestHeader(value = "X-Viber-Content-Signature", required = false) String sig) {
        if (!viber.isEnabled()) return ResponseEntity.notFound().build();
        if (body == null || !viber.validSignature(body, sig)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            viber.handle(JSON.readTree(body));
        } catch (Exception e) {
            log.error("Viber: не вдалося обробити подію", e);
        }
        return ResponseEntity.ok("ok");
    }

    /** Перевірка адреси вебхука з боку Meta. */
    @GetMapping("/whatsapp")
    public ResponseEntity<String> whatsappVerify(@RequestParam(value = "hub.mode", required = false) String mode,
                                                 @RequestParam(value = "hub.verify_token", required = false) String token,
                                                 @RequestParam(value = "hub.challenge", required = false) String challenge) {
        if (!whatsapp.isEnabled()) return ResponseEntity.notFound().build();
        if ("subscribe".equals(mode) && whatsapp.validVerifyToken(token) && challenge != null) {
            return ResponseEntity.ok().contentType(org.springframework.http.MediaType.TEXT_PLAIN).body(challenge);
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    @PostMapping("/whatsapp")
    public ResponseEntity<String> whatsapp(@RequestBody(required = false) byte[] body,
                                           @RequestHeader(value = "X-Hub-Signature-256", required = false) String sig) {
        if (!whatsapp.isEnabled()) return ResponseEntity.notFound().build();
        if (body == null || !whatsapp.validSignature(body, sig)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            whatsapp.handle(JSON.readTree(body));
        } catch (Exception e) {
            log.error("WhatsApp: не вдалося обробити подію", e);
        }
        return ResponseEntity.ok("ok");
    }
}
