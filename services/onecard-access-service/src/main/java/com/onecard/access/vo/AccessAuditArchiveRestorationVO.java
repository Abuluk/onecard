package com.onecard.access.vo;

import com.onecard.access.service.AccessAuditArchiveService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

public record AccessAuditArchiveRestorationVO(UUID archiveId, String contentDigest, JsonNode content) {

    public static AccessAuditArchiveRestorationVO from(AccessAuditArchiveService.ArchiveRestoration restoration,
            JsonMapper jsonMapper) {
        return new AccessAuditArchiveRestorationVO(restoration.archiveId(), restoration.contentDigest(),
                jsonMapper.valueToTree(restoration.payload()));
    }
}
