package com.onecard.notification.service;

import com.onecard.common.exception.BizException;
import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.dto.NotificationTemplateDTO;
import com.onecard.notification.entity.NotificationTemplateRecord;
import com.onecard.notification.mapper.NotificationTemplateMapper;
import com.onecard.notification.vo.NotificationTemplateVO;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
@Validated
public class NotificationTemplateService {
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([a-zA-Z][a-zA-Z0-9_]{0,63})\\s*}}" );
    private static final Set<String> FORBIDDEN_VARIABLES = Set.of("phone", "phoneNumber", "token", "cardNumber",
            "credential", "secret", "password");
    private final NotificationTemplateMapper mapper;
    private final JsonMapper json;
    private final Clock clock;

    @Autowired
    public NotificationTemplateService(NotificationTemplateMapper mapper, JsonMapper json) {
        this(mapper, json, Clock.systemUTC());
    }

    NotificationTemplateService(NotificationTemplateMapper mapper, JsonMapper json, Clock clock) {
        this.mapper = mapper;
        this.json = json;
        this.clock = clock;
    }

    public NotificationTemplateVO create(@Valid NotificationTemplateDTO request) {
        validate(request);
        Instant now = clock.instant();
        try {
            mapper.insert(request.templateCode(), request.templateVersion(), request.channel(), request.locale(),
                    request.body(), writeVariables(request.variables()), request.actorRef(), now);
        } catch (DuplicateKeyException exception) {
            throw new BizException("TEMPLATE_CONFLICT", "Notification template version already exists");
        }
        return toView(mapper.find(request.templateCode(), request.templateVersion(), request.channel(), request.locale()));
    }

    public NotificationTemplateVO publish(String code, int version, NotificationChannel channel, String locale,
            String actorRef) {
        NotificationTemplateRecord template = require(code, version, channel, locale);
        if (!"DRAFT".equals(template.status())) {
            throw new BizException("TEMPLATE_STATE_INVALID", "Only a draft template can be published");
        }
        Instant now = clock.instant();
        if (!mapper.updateStatus(code, version, channel, locale, "PUBLISHED", actorRef, now, now)) {
            throw new BizException("TEMPLATE_NOT_FOUND", "Notification template was not found");
        }
        return toView(mapper.find(code, version, channel, locale));
    }

    public NotificationTemplateVO deactivate(String code, int version, NotificationChannel channel, String locale,
            String actorRef) {
        require(code, version, channel, locale);
        Instant now = clock.instant();
        if (!mapper.updateStatus(code, version, channel, locale, "DISABLED", actorRef, null, now)) {
            throw new BizException("TEMPLATE_NOT_FOUND", "Notification template was not found");
        }
        return toView(mapper.find(code, version, channel, locale));
    }

    public List<NotificationTemplateVO> list(String code) {
        return mapper.list(code, 100).stream().map(NotificationTemplateService::toView).toList();
    }

    public String render(String code, NotificationChannel channel, String locale, JsonNode payload) {
        NotificationTemplateRecord template = mapper.findPublished(code, channel, locale);
        if (template == null) throw new BizException("TEMPLATE_NOT_AVAILABLE", "Published notification template was not found");
        String rendered = template.body();
        Matcher matcher = VARIABLE.matcher(rendered);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String variable = matcher.group(1);
            if (!template.variables().contains(variable) || FORBIDDEN_VARIABLES.contains(variable)) {
                throw new BizException("TEMPLATE_VARIABLE_INVALID", "Notification template variable is not allowed");
            }
            JsonNode value = payload == null ? null : payload.get(variable);
            if (value == null || value.isNull() || !value.isValueNode()) {
                throw new BizException("TEMPLATE_VARIABLE_MISSING", "Notification template variable is missing");
            }
            String text = value.isTextual() ? value.asString() : value.toString();
            matcher.appendReplacement(result, Matcher.quoteReplacement(text));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private void validate(NotificationTemplateDTO request) {
        if (request.templateVersion() < 1) throw new BizException("VALIDATION_ERROR", "Template version is invalid");
        TreeSet<String> variables = new TreeSet<>(request.variables());
        if (!variables.equals(request.variables())) throw new BizException("VALIDATION_ERROR", "Template variables are invalid");
        Matcher matcher = VARIABLE.matcher(request.body());
        while (matcher.find()) {
            String variable = matcher.group(1);
            if (!variables.contains(variable) || FORBIDDEN_VARIABLES.contains(variable)) {
                throw new BizException("TEMPLATE_VARIABLE_INVALID", "Template body contains an undeclared variable");
            }
        }
        if (request.body().contains("${") || request.body().contains("<script")) {
            throw new BizException("TEMPLATE_BODY_INVALID", "Template body contains an unsupported expression");
        }
    }

    private String writeVariables(Set<String> variables) {
        return json.writeValueAsString(new TreeSet<>(variables));
    }

    private NotificationTemplateRecord require(String code, int version, NotificationChannel channel, String locale) {
        NotificationTemplateRecord template = mapper.find(code, version, channel, locale);
        if (template == null) throw new BizException("TEMPLATE_NOT_FOUND", "Notification template was not found");
        return template;
    }

    private static NotificationTemplateVO toView(NotificationTemplateRecord template) {
        return new NotificationTemplateVO(template.templateId(), template.templateCode(), template.templateVersion(),
                template.channel(), template.locale(), template.status(), template.variables(), template.actorRef(),
                template.publishedAt(), template.updateTime());
    }
}
