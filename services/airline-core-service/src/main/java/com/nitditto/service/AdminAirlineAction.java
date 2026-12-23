package com.nitditto.service;

import com.nitditto.enums.AirlineStatus;
import java.util.Set;

public enum AdminAirlineAction {
  APPROVE(AirlineStatus.ACTIVE, "AIRLINE_APPROVED", false, AirlineStatus.PENDING),
  REACTIVATE(AirlineStatus.ACTIVE, "AIRLINE_REACTIVATED", false, AirlineStatus.SUSPENDED, AirlineStatus.BANNED),
  SUSPEND(AirlineStatus.SUSPENDED, "AIRLINE_SUSPENDED", true, AirlineStatus.PENDING, AirlineStatus.ACTIVE),
  BAN(AirlineStatus.BANNED, "AIRLINE_BANNED", true, AirlineStatus.PENDING, AirlineStatus.ACTIVE, AirlineStatus.SUSPENDED);

  private final AirlineStatus target;
  private final String auditAction;
  private final boolean requiresReason;
  private final Set<AirlineStatus> allowedFrom;

  AdminAirlineAction(final AirlineStatus target, final String auditAction, final boolean requiresReason,
      final AirlineStatus... allowedFrom) {
    this.target = target;
    this.auditAction = auditAction;
    this.requiresReason = requiresReason;
    this.allowedFrom = Set.of(allowedFrom);
  }

  public AirlineStatus target() {
    return this.target;
  }

  public String auditAction() {
    return this.auditAction;
  }

  public boolean requiresReason() {
    return this.requiresReason;
  }

  public boolean allowedFrom(final AirlineStatus current) {
    return this.allowedFrom.contains(current);
  }
}
