package com.prizm.campaign;

import com.prizm.campaign.dto.FailureReason;
import com.prizm.campaign.dto.RedeemResponse;
import com.prizm.campaign.model.Campaign;
import com.prizm.campaign.repository.CampaignRepository;
import com.prizm.campaign.repository.VoucherRepository;
import com.prizm.campaign.service.VoucherService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Per-user redemption limit. Each test runs in a transaction that is rolled back,
 * so tests don't consume seed vouchers for each other.
 */
@SpringBootTest
@Transactional
class RedemptionLimitTest {

    @Autowired private VoucherService voucherService;
    @Autowired private CampaignRepository campaignRepository;
    @Autowired private VoucherRepository voucherRepository;

    @Test
    void existingCampaignsDefaultToLimitOfTwo() {
        for (Campaign c : campaignRepository.findAll()) {
            assertEquals(2, c.getMaxRedemptionsPerUser(), "campaign " + c.getId());
        }
    }

    @Test
    void userIsRejectedAfterReachingLimit() {
        assertEquals("OK", voucherService.redeem("RAYA-0002", "limit-user").getResult());
        assertEquals("OK", voucherService.redeem("RAYA-0003", "limit-user").getResult());

        RedeemResponse third = voucherService.redeem("RAYA-0006", "limit-user");
        assertEquals("FAILED", third.getResult());
        assertEquals(FailureReason.USER_LIMIT_REACHED, third.getReason());
        assertNotNull(third.getMessage());
    }

    @Test
    void rejectedRedemptionLeavesStockAndVoucherUntouched() {
        voucherService.redeem("RAYA-0002", "limit-user");
        voucherService.redeem("RAYA-0003", "limit-user");
        int stockBefore = campaignRepository.findById(1L).get().getRemainingStock();

        voucherService.redeem("RAYA-0006", "limit-user");

        assertEquals(stockBefore, campaignRepository.findById(1L).get().getRemainingStock());
        assertEquals("ACTIVE", voucherRepository.findByCode("RAYA-0006").getStatus());
    }

    @Test
    void voidedRedemptionsDoNotCountTowardLimit() {
        // Seed: user-99 has one REDEEMED and one VOID voucher in campaign 1 -> counts as 1.
        assertEquals("OK", voucherService.redeem("RAYA-0002", "user-99").getResult());

        RedeemResponse next = voucherService.redeem("RAYA-0003", "user-99");
        assertEquals(FailureReason.USER_LIMIT_REACHED, next.getReason());
    }

    @Test
    void limitIsPerCampaign() {
        voucherService.redeem("RAYA-0002", "limit-user");
        voucherService.redeem("RAYA-0003", "limit-user");

        assertEquals("OK", voucherService.redeem("MRDK-0001", "limit-user").getResult());
    }

    @Test
    void limitIsPerUser() {
        voucherService.redeem("RAYA-0002", "limit-user");
        voucherService.redeem("RAYA-0003", "limit-user");

        assertEquals("OK", voucherService.redeem("RAYA-0006", "other-user").getResult());
    }

    @Test
    void campaignCanConfigureHigherLimit() {
        Campaign campaign = campaignRepository.findById(1L).get();
        campaign.setMaxRedemptionsPerUser(3);
        campaignRepository.save(campaign);

        assertEquals("OK", voucherService.redeem("RAYA-0002", "limit-user").getResult());
        assertEquals("OK", voucherService.redeem("RAYA-0003", "limit-user").getResult());
        assertEquals("OK", voucherService.redeem("RAYA-0006", "limit-user").getResult());
    }

    @Test
    void existingFailuresCarryReason() {
        assertEquals(FailureReason.VOUCHER_NOT_FOUND, voucherService.redeem("NOPE-9999", "u").getReason());
        assertEquals(FailureReason.VOUCHER_ALREADY_REDEEMED, voucherService.redeem("RAYA-0004", "u").getReason());
        assertEquals(FailureReason.VOUCHER_VOID, voucherService.redeem("RAYA-0005", "u").getReason());
        assertEquals(FailureReason.CAMPAIGN_INACTIVE, voucherService.redeem("EXPD-0001", "u").getReason());
    }
}
