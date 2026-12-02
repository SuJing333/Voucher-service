package com.prizm.campaign.dto;

/** Machine-readable reason for a failed voucher operation. */
public enum FailureReason {
    VOUCHER_NOT_FOUND,
    VOUCHER_ALREADY_REDEEMED,
    VOUCHER_VOID,
    CAMPAIGN_NOT_FOUND,
    CAMPAIGN_INACTIVE,
    CAMPAIGN_OUT_OF_STOCK,
    USER_LIMIT_REACHED
}
