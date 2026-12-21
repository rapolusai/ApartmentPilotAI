package com.rapolus.apartmentpilotai.operations;
import com.rapolus.apartmentpilotai.api.*;
import com.rapolus.apartmentpilotai.security.*;
import com.rapolus.apartmentpilotai.store.Db;
import com.rapolus.apartmentpilotai.domain.OperationsRules;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import java.util.*;
import java.time.*;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
/** Subscription ledger only: no client claim is accepted as payment or independently verified activation. */ @Service public class SubscriptionService {
    public record Entitlement(boolean allowed,String state,String trialEndsAt,boolean referralApplied) { }
    private final Db db;
    private final String providerKey;
    private final boolean playBilling;
    public SubscriptionService(Db db,@Value("${app.provider-key:}")String key,@Value("${app.play.enabled:false}")boolean playBilling) {
        this.db=db;
        this.providerKey=key;
        this.playBilling=playBilling;
    }
    public boolean playBilling() {
        return playBilling;
    }
    public void provider(String supplied) {
        if(providerKey.length()<32||supplied==null||!MessageDigest.isEqual(providerKey.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))throw new ApiError(org.springframework.http.HttpStatus.FORBIDDEN,"Provider verification is not configured or authorised.");
    }
    private int price(UUID tenant) {
        return OperationsRules.planPrice((int)db.count("select count(*) from ap_flat where tenant_id=?",tenant));
    }
    // No 0/O, 1/I/L: codes are read aloud and typed by hand. 31^8 combinations.
    private static final String CODE_ALPHABET="23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final java.security.SecureRandom RANDOM=new java.security.SecureRandom();
    /** New referral codes look like AP-7KQ4-M2XD. Codes issued earlier keep working unchanged. */
    static String referralCode() {
        StringBuilder out=new StringBuilder("AP-");
        for(int i=0; i<8; i++) {
            if(i==4)out.append('-');
            out.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return out.toString();
    }
    private Map<String,Object> ensure(UUID tenant) {
        db.lockTenant(tenant);
        var tenantRow=db.one("select created_at from ap_tenant where id=?",tenant);
        LocalDate start=Instant.parse(tenantRow.get("createdAt").toString()).atZone(ZoneId.of("Asia/Kolkata")).toLocalDate();
        db.update("insert into ap_subscription(tenant_id,activated_at,first_end,referral_code) values(?,?,?,?) on conflict(tenant_id) do nothing",tenant,V.sql(start),V.sql(start.plusMonths(1)),referralCode());
        var s=db.one("select * from ap_subscription where tenant_id=?",tenant);
        LocalDate cursor=start;
        // Billing cycles are anchored to the original anniversary, including short months.
        for(int cycle=0; cycle<120&&!cursor.isAfter(V.today()); cycle++) {
            LocalDate next=start.plusMonths(cycle+1L);
            db.update("insert into ap_subscription_invoice(id,tenant_id,starts_on,ends_on,amount) values(?,?,?,?,?) on conflict(tenant_id,starts_on) do nothing",UUID.randomUUID(),tenant,V.sql(cursor),V.sql(next),BigDecimal.valueOf(price(tenant)));
            cursor=next;
        }
        // The first month is the free trial. Waive its invoice once; a payment already recorded is left as is.
        db.update("update ap_subscription_invoice set credit=amount,status='WAIVED' where tenant_id=? and starts_on=? and paid=0 and credit=0",tenant,V.sql(start));
        return s;
    }
    /** Trial lasts the whole first month (to the first-month end at 00:00 IST), and never less than the stored trial end. */
    static Instant trialEnd(Instant storedTrialEnd,LocalDate firstEnd) {
        Instant monthEnd=firstEnd.atStartOfDay(ZoneId.of("Asia/Kolkata")).toInstant();
        return storedTrialEnd.isAfter(monthEnd)?storedTrialEnd:monthEnd;
    }
    @Transactional(readOnly=true) public Entitlement entitlement(UUID tenant) {
        LocalDate today=V.today();
        // The waived trial-month invoice does not count as a paid subscription; the trial state covers that month.
        // A valid Google Play subscription covers the apartment whoever bought it (Admin handover keeps it active).
        // CANCELED means auto-renew is off but the paid period still runs to its expiry.
        // An auto-renewing purchase keeps access for up to 1 hour past its expiry while Play's renewal notice arrives; Play's EXPIRED/ON_HOLD state ends it at once.
        var row=db.one("select t.trial_ends_at,t.created_at, exists(select 1 from ap_subscription_invoice i left join ap_subscription s on s.tenant_id=i.tenant_id where i.tenant_id=t.id and i.starts_on<=? and i.ends_on>? and i.credit+i.paid=i.amount and (s.activated_at is null or i.starts_on<>s.activated_at)) as current_invoice_covered, exists(select 1 from ap_play_purchase p where p.tenant_id=t.id and p.replaced_by is null and p.state in ('SUBSCRIPTION_STATE_ACTIVE','SUBSCRIPTION_STATE_IN_GRACE_PERIOD','SUBSCRIPTION_STATE_CANCELED') and (p.expiry_at>now() or p.auto_renewing and p.state<>'SUBSCRIPTION_STATE_CANCELED' and p.expiry_at>now()-interval '1 hour')) as play_covered, exists(select 1 from ap_referral r where r.referred_id=t.id) as referral_applied from ap_tenant t where t.id=?",V.sql(today),V.sql(today),tenant);
        LocalDate firstDay=Instant.parse(row.get("createdAt").toString()).atZone(ZoneId.of("Asia/Kolkata")).toLocalDate();
        Instant stored=Instant.parse(row.get("trialEndsAt").toString());
        // With Play Billing the stored trial end is final (5 days for new apartments; V16 kept existing apartments' end).
        Instant trialEndsAt=playBilling?stored:trialEnd(stored,firstDay.plusMonths(1));
        boolean covered=Boolean.TRUE.equals(row.get("currentInvoiceCovered"))||playBilling&&Boolean.TRUE.equals(row.get("playCovered"));
        var state=SubscriptionAccessPolicy.state(Instant.now(),trialEndsAt,covered);
        return new Entitlement(SubscriptionAccessPolicy.allowed(state),state.name(),trialEndsAt.toString(),Boolean.TRUE.equals(row.get("referralApplied")));
    }
    @Transactional public Map<String,Object> summary(Account a) {
        a.requireAdmin();
        var s=ensure(a.tenantId());
        int count=(int)db.count("select count(*) from ap_flat where tenant_id=?",a.tenantId());
        var invoices=db.rows("select * from ap_subscription_invoice where tenant_id=? order by starts_on desc",a.tenantId());
        Map<String,Object> out=new LinkedHashMap<>(s);
        out.put("flats",count);
        out.put("price",price(a.tenantId()));
        out.put("category",count<=10?"A":count<=30?"B":count<=50?"C":count<=100?"D":"E");
        out.put("invoices",invoices);
        Entitlement access=entitlement(a.tenantId());
        out.put("status",access.state());
        out.put("accessAllowed",access.allowed());
        out.put("trialEndsAt",access.trialEndsAt());
        out.put("referralApplied",access.referralApplied());
        out.put("referrals",db.rows("select r.id,r.created_at,r.rewarded,t.name as apartment_name,(s.installed_at is not null) as installed,(s.verified_at is not null) as verified from ap_referral r join ap_tenant t on t.id=r.referred_id left join ap_subscription s on s.tenant_id=r.referred_id where r.referrer_id=? order by r.created_at",a.tenantId()));
        out.put("checkoutConfigured",false);
        out.put("automaticDebit",false);
        out.put("firstMonthOnly",true);
        return out;
    }
    @Transactional public Object installed(Account a) {
        a.requireAdmin();
        ensure(a.tenantId());
        db.update("update ap_subscription set installed_at=coalesce(installed_at,now()) where tenant_id=?",a.tenantId());
        return Map.of("recorded",true,"qualified",false,"message","App registration alone does not qualify a referral.");
    }
    @Transactional public Object acceptOffer(Account a,Map<String,Object> p) {
        a.requireAdmin();
        if(!Boolean.TRUE.equals(p.get("terms")))throw new IllegalArgumentException("Accept the referral offer rules.");
        promotionLock();
        var s=ensure(a.tenantId());
        if(s.get("offerAcceptedAt")!=null)return Map.of("accepted",true,"qualified",award(a.tenantId()),"termsVersion",s.get("offerTermsVersion"));
        if(!OperationsRules.withinFirstMonth(LocalDate.parse(s.get("activatedAt").toString()),LocalDate.parse(s.get("firstEnd").toString()),V.today()))throw ApiError.conflict("The first-month offer window has ended.");
        db.update("update ap_subscription set offer_accepted_at=now(),offer_terms_version='2026-09-v1' where tenant_id=?",a.tenantId());
        db.audit(a.tenantId(),a.actorId(),"REFERRAL_OFFER_ACCEPTED",a.tenantId(),null,"Terms 2026-09-v1; provider verification still required");
        boolean qualified=award(a.tenantId());
        return Map.of("accepted",true,"qualified",qualified,"termsVersion","2026-09-v1");
    }
    @Transactional public Object claim(Account a,Map<String,Object> p) {
        a.requireAdmin();
        promotionLock();
        String code=V.text(p,"code",24).toUpperCase(Locale.ROOT);
        // An unknown code is a correctable input error for the form, not a missing page.
        var referrer=db.find("select tenant_id from ap_subscription where referral_code=?",code).orElseThrow(()->new IllegalArgumentException("Referral code not found. Check the code and try again."));
        UUID source=(UUID)referrer.get("tenantId");
        if(source.equals(a.tenantId()))throw ApiError.conflict("You cannot refer your own apartment.");
        lockPair(source,a.tenantId());
        var s=ensure(a.tenantId());
        ensure(source);
        LocalDate begin=LocalDate.parse(s.get("activatedAt").toString()),end=LocalDate.parse(s.get("firstEnd").toString());
        if(!OperationsRules.withinFirstMonth(begin,end,V.today()))throw ApiError.conflict("The first-month referral window has ended.");
        var previous=db.find("select referrer_id,id from ap_referral where referred_id=?",a.tenantId());
        if(previous.isPresent()) {
            if(previous.get().get("referrerId").equals(source))return Map.of("id",previous.get().get("id"));
            throw ApiError.conflict("This apartment already has a referrer.");
        }
        // Unique referred_id gives one parent per apartment. Walk ancestors to reject cycles.
        UUID cursor=source;
        Set<UUID> seen=new HashSet<>();
        while(cursor!=null) {
            if(cursor.equals(a.tenantId())||!seen.add(cursor))throw ApiError.conflict("Circular referrals are not permitted.");
            var parent=db.find("select referrer_id from ap_referral where referred_id=?",cursor);
            cursor=parent.isEmpty()?null:(UUID)parent.get().get("referrerId");
        }
        UUID id=UUID.randomUUID();
        db.update("insert into ap_referral(id,referrer_id,referred_id) values(?,?,?)",id,source,a.tenantId());
        db.audit(a.tenantId(),a.actorId(),"REFERRAL_LINKED",id,null,"First month only");
        award(source);
        return Map.of("id",id);
    }
    private void lockPair(UUID a,UUID b) {
        if(a.compareTo(b)<0) {
            db.lockTenant(a);
            db.lockTenant(b);
        } else {
            db.lockTenant(b);
            db.lockTenant(a);
        }
    }
    private void promotionLock() {
        db.rows("select pg_advisory_xact_lock(72020402)");
    }
    @Transactional public Object verify(String key,UUID tenant,Map<String,Object> p) {
        provider(key);
        promotionLock();
        var parent=db.find("select referrer_id from ap_referral where referred_id=?",tenant);
        UUID root=parent.isEmpty()?tenant:(UUID)parent.get().get("referrerId");
        // Single promotion lock serialises cross-tenant rewards and prevents referral/activation races.
        var s=ensure(tenant);
        // Idempotent: a repeat keeps the original verifier and time, writes no second audit row and awards nothing again.
        if(s.get("verifiedAt")!=null)return Map.of("verified",true,"alreadyVerified",true,"verifiedAt",s.get("verifiedAt"),"verifiedBy",String.valueOf(s.get("verifiedBy")));
        if(s.get("installedAt")==null)throw ApiError.conflict("The apartment Admin must first register this app installation.");
        // Any approved flat member counts: promoting the only resident to Treasurer must not block verification.
        if(db.count("select count(*) from ap_user where tenant_id=? and role in ('RESIDENT','TREASURER') and flat_id is not null and status='ACTIVE'",tenant)<1)throw ApiError.conflict("At least one approved resident is required for activation review.");
        String verifier=V.text(p,"verifiedBy",80);
        if(!V.bool(p,"identityAndApartmentVerified",false))throw new IllegalArgumentException("Independent apartment and authorised-admin verification is required.");
        db.update("update ap_subscription set verified_at=now(),verified_by=? where tenant_id=? and verified_at is null",verifier,tenant);
        db.audit(tenant,null,"PROVIDER_ACTIVATION_VERIFIED",tenant,null,verifier);
        award(root);
        award(tenant);
        var done=db.one("select verified_at,verified_by from ap_subscription where tenant_id=?",tenant);
        return Map.of("verified",true,"alreadyVerified",false,"verifiedAt",done.get("verifiedAt"),"verifiedBy",String.valueOf(done.get("verifiedBy")));
    }
    private boolean eligible(UUID tenant) {
        var s=ensure(tenant);
        return OperationsRules.withinFirstMonth(LocalDate.parse(s.get("activatedAt").toString()),LocalDate.parse(s.get("firstEnd").toString()),V.today());
    }
    private boolean award(UUID root) {
        if(db.count("select count(*) from ap_referral_award where referrer_id=?",root)>0||!eligible(root))return false;
        var rootState=db.one("select verified_at,installed_at,offer_accepted_at from ap_subscription where tenant_id=?",root);
        // The referring Admin must accept the offer. Referred apartments are not required to opt in themselves.
        if(rootState.get("verifiedAt")==null||rootState.get("installedAt")==null||rootState.get("offerAcceptedAt")==null)return false;
        var children=db.rows("select r.id,r.referred_id from ap_referral r join ap_subscription s on s.tenant_id=r.referred_id where r.referrer_id=? and s.verified_at is not null and s.installed_at is not null order by r.created_at,r.id",root);
        if(children.size()<2)return false;
        List<Map<String,Object>> valid=new ArrayList<>();
        for(var child:children)if(eligible((UUID)child.get("referredId")))valid.add(child);
        if(valid.size()<2)return false;
        // Exactly one reward per first invoice. Further referrals never extend the period.
        db.update("insert into ap_referral_award(referrer_id,first_child,second_child) values(?,?,?)",root,valid.get(0).get("referredId"),valid.get(1).get("referredId"));
        waive(root);
        for(var child:valid.subList(0,2)) {
            waive((UUID)child.get("referredId"));
            db.update("update ap_referral set rewarded=true where id=?",child.get("id"));
        }
        return true;
    }
    private void waive(UUID tenant) {
        var s=ensure(tenant);
        // Month one is already the free trial, so the reward waives the first paid month.
        LocalDate start=LocalDate.parse(s.get("activatedAt").toString());
        db.update("insert into ap_subscription_invoice(id,tenant_id,starts_on,ends_on,amount) values(?,?,?,?,?) on conflict(tenant_id,starts_on) do nothing",UUID.randomUUID(),tenant,V.sql(start.plusMonths(1)),V.sql(start.plusMonths(2)),BigDecimal.valueOf(price(tenant)));
        var i=db.one("select id,amount,paid,credit from ap_subscription_invoice where tenant_id=? and starts_on=?",tenant,V.sql(start.plusMonths(1)));
        if(((BigDecimal)i.get("credit")).compareTo((BigDecimal)i.get("amount"))==0)return;
        if(((BigDecimal)i.get("paid")).signum()>0) {
            db.update("insert into ap_subscription_refund_review(invoice_id,tenant_id,reason) values(?,?,?) on conflict do nothing",i.get("id"),tenant,"First-paid-month reward earned after payment; verify refund manually; no further credit");
            db.audit(tenant,null,"REFERRAL_REFUND_REVIEW",i.get("id"),null,"Already paid: provider refund review needed, no automatic extra free month");
            return;
        }
        db.update("update ap_subscription_invoice set credit=amount,status='WAIVED' where id=? and paid=0",i.get("id"));
        db.audit(tenant,null,"FIRST_PAID_MONTH_WAIVED",i.get("id"),null,"Referral reward; later invoices unchanged");
    }
    @Transactional public Object settle(String key,UUID invoice,Map<String,Object> p) {
        provider(key);
        var target=db.one("select tenant_id from ap_subscription_invoice where id=?",invoice);
        UUID tenant=(UUID)target.get("tenantId");
        db.lockTenant(tenant);
        String ref=V.text(p,"reference",100);
        var amount=V.money(p,"amount");
        var old=db.find("select id,invoice_id,amount from ap_provider_payment where provider_reference=?",ref);
        if(old.isPresent()) {
            if(!old.get().get("invoiceId").equals(invoice)||((BigDecimal)old.get().get("amount")).compareTo(amount)!=0)throw ApiError.conflict("Provider reference was already used.");
            return Map.of("id",old.get().get("id"));
        }
        if(!V.bool(p,"verified",false))throw new IllegalArgumentException("Provider payment verification is required.");
        var i=db.one("select * from ap_subscription_invoice where tenant_id=? and id=?",tenant,invoice);
        BigDecimal due=((BigDecimal)i.get("amount")).subtract((BigDecimal)i.get("credit")).subtract((BigDecimal)i.get("paid"));
        if(amount.compareTo(due)!=0)throw ApiError.conflict("Payment must match the remaining invoice amount.");
        UUID id=UUID.randomUUID();
        db.update("insert into ap_provider_payment(id,tenant_id,invoice_id,provider_reference,amount) values(?,?,?,?,?)",id,tenant,invoice,ref,amount);
        db.update("update ap_subscription_invoice set paid=paid+?,status='PAID' where id=?",amount,invoice);
        db.audit(tenant,null,"PROVIDER_PAYMENT_VERIFIED",invoice,null,ref);
        return Map.of("id",id,"status","PAID");
    }
}
