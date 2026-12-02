package com.prizm.campaign.service;

import com.prizm.campaign.dto.FailureReason;
import com.prizm.campaign.dto.RedeemResponse;
import com.prizm.campaign.model.Campaign;
import com.prizm.campaign.model.Redemption;
import com.prizm.campaign.model.Voucher;
import com.prizm.campaign.repository.CampaignRepository;
import com.prizm.campaign.repository.RedemptionRepository;
import com.prizm.campaign.repository.VoucherRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.Optional;

@Service
public class VoucherService {

    private static final Logger log = LoggerFactory.getLogger(VoucherService.class);

    @Autowired
    private VoucherRepository voucherRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private RedemptionRepository redemptionRepository;

    @Autowired
    private AuditClient auditClient;

    private final TransactionTemplate transactionTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    public VoucherService(PlatformTransactionManager transactionManager) {
        // READ COMMITTED explicitly: the voucher is read before the campaign lock is taken, and under
        // REPEATABLE READ (e.g. MySQL's default) the post-lock re-reads would see that stale snapshot.
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public RedeemResponse redeem(String code, String userId) {

        // All checks and writes run in one transaction holding a row lock on the campaign,
        // so concurrent redemptions can't overshoot stock or the per-user limit.
        Redeemed redeemed = transactionTemplate.execute(status -> redeemLocked(code, userId));

        if (redeemed.response() != null) {
            return redeemed.response();
        }

        // Audit runs after commit so a slow audit endpoint doesn't hold the campaign lock.
        try {
            auditClient.recordRedemption(redeemed.clientCode(), redeemed.voucherCode(), userId);
        } catch (Exception e) {
            log.error("audit call failed");
        }

        return RedeemResponse.ok(redeemed.voucherCode(), redeemed.remainingStock());
    }

    private Redeemed redeemLocked(String code, String userId) {

        Voucher voucher = voucherRepository.findByCode(code);
        if (voucher == null) {
            return Redeemed.failed(FailureReason.VOUCHER_NOT_FOUND, "Voucher not found");
        }

        // Take the campaign lock before checking voucher status: a concurrent redemption of the
        // same code blocks here, then sees the committed REDEEMED status after the refresh.
        Optional<Campaign> found = campaignRepository.findByIdForUpdate(voucher.getCampaignId());
        if (found.isEmpty()) {
            return new Redeemed(campaignNotFound(voucher), null, null, null);
        }
        Campaign campaign = found.get();
        entityManager.refresh(voucher);

        if ("REDEEMED".equals(voucher.getStatus())) {
            return Redeemed.failed(FailureReason.VOUCHER_ALREADY_REDEEMED, "Voucher already redeemed");
        }

        if ("VOID".equals(voucher.getStatus())) {
            return Redeemed.failed(FailureReason.VOUCHER_VOID, "Voucher is void");
        }

        if (!campaign.isActive()) {
            return Redeemed.failed(FailureReason.CAMPAIGN_INACTIVE, "Campaign is not active");
        }

        if (campaign.getRemainingStock() <= 0) {
            return Redeemed.failed(FailureReason.CAMPAIGN_OUT_OF_STOCK, "Campaign out of stock");
        }

        int limit = campaign.getMaxRedemptionsPerUser();
        if (redemptionRepository.countActiveRedemptions(campaign.getId(), userId) >= limit) {
            return Redeemed.failed(FailureReason.USER_LIMIT_REACHED,
                    "User has reached the redemption limit (" + limit + ") for this campaign");
        }

        voucher.setStatus("REDEEMED");
        voucher.setRedeemedBy(userId);
        voucher.setRedeemedAt(new Date());
        voucherRepository.save(voucher);

        campaign.setRemainingStock(campaign.getRemainingStock() - 1);
        campaignRepository.save(campaign);

        Redemption redemption = new Redemption(
                voucher.getId(), campaign.getId(), userId, new Date());
        redemptionRepository.save(redemption);

        return new Redeemed(null, campaign.getClientCode(), voucher.getCode(), campaign.getRemainingStock());
    }

    /** Result of the transactional part of a redemption: either a failure response or the data needed to finish. */
    private record Redeemed(RedeemResponse response, String clientCode, String voucherCode, Integer remainingStock) {
        static Redeemed failed(FailureReason reason, String message) {
            return new Redeemed(RedeemResponse.fail(reason, message), null, null, null);
        }
    }

    /**
     * Voids a voucher. Voiding a REDEEMED voucher reverses the redemption: one unit of stock goes
     * back to the campaign and the redemption row is stamped with voided_at (the user's slot under
     * the per-user limit frees up because only REDEEMED vouchers count).
     */
    public RedeemResponse voidVoucher(String code) {
        return transactionTemplate.execute(status -> voidLocked(code));
    }

    private RedeemResponse voidLocked(String code) {
        Voucher voucher = voucherRepository.findByCode(code);
        if (voucher == null) {
            return RedeemResponse.fail(FailureReason.VOUCHER_NOT_FOUND, "Voucher not found");
        }

        // Same lock as redeem, so a void can't interleave with a redemption of this voucher.
        Optional<Campaign> found = campaignRepository.findByIdForUpdate(voucher.getCampaignId());
        if (found.isEmpty()) {
            return campaignNotFound(voucher);
        }
        Campaign campaign = found.get();
        entityManager.refresh(voucher);

        if ("VOID".equals(voucher.getStatus())) {
            return RedeemResponse.fail(FailureReason.VOUCHER_VOID, "Voucher is already void");
        }

        if ("REDEEMED".equals(voucher.getStatus())) {
            // Never restore above total_stock: if stock counts were already inconsistent
            // (e.g. edited by hand), keep the invariant remaining <= total.
            if (campaign.getRemainingStock() < campaign.getTotalStock()) {
                campaign.setRemainingStock(campaign.getRemainingStock() + 1);
                campaignRepository.save(campaign);
            } else {
                log.warn("campaign {} already at total stock; not restoring stock for voided voucher {}",
                        campaign.getId(), voucher.getCode());
            }

            Date now = new Date();
            for (Redemption r : redemptionRepository.findByVoucherId(voucher.getId())) {
                if (r.getVoidedAt() == null) {
                    r.setVoidedAt(now);
                    redemptionRepository.save(r);
                }
            }
        }

        voucher.setStatus("VOID");
        voucherRepository.save(voucher);
        log.info("voucher {} voided", voucher.getCode());
        return RedeemResponse.ok(voucher.getCode(), campaign.getRemainingStock());
    }

    private RedeemResponse campaignNotFound(Voucher voucher) {
        log.error("voucher {} references missing campaign {}", voucher.getCode(), voucher.getCampaignId());
        return RedeemResponse.fail(FailureReason.CAMPAIGN_NOT_FOUND, "Campaign not found");
    }
}
