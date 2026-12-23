package com.nitditto.payload.response;

import com.nitditto.enums.UserRole;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogResponse {

    private UUID id;
    private Instant occurredAt;
    private UUID actorId;
    private String actorName;
    private String actorEmail;
    private UserRole actorRole;
    private String action;
    private String resourceType;
    private UUID resourceId;
    private UUID airlineId;
    private Map<String, String> detail;
}
