    package com.jonbrix.inventory.archive.dto;

    import lombok.Builder;
    import lombok.Getter;

    import java.math.BigDecimal;
    import java.time.LocalDate;
    import java.time.OffsetDateTime;

@Getter
@Builder
public class ArchivedMechanicItemResponse {
    private Long mechanicId;
    private String mechanicCode;
    private String fullName;
    private String itemType;
    private BigDecimal defaultFee;
    private BigDecimal earningsAdjustment;
    private String status;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
