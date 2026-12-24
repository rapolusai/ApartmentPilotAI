package com.rapolus.apartmentpilotai.operations;
import com.rapolus.apartmentpilotai.api.ApiError;
import com.rapolus.apartmentpilotai.security.Account;
import com.rapolus.apartmentpilotai.store.Db;
import com.rapolus.apartmentpilotai.whatsapp.WhatsAppGateway;
import java.util.*;
import org.slf4j.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
/**
 * WhatsApp alerts to the technician (vendor) whose type matches an issue's category.
 * Raising an issue only queues rows in ap_tech_alert; {@link TechAlertJob} sends them, so the app never waits on WhatsApp.
 */
@Service public class TechAlertService {
    /** Issue categories, the same list the app offers when reporting an issue. Vendors pick their type from it. */
    public static final List<String> CATEGORIES=List.of("Water","Power","Lift","Plumbing","Cleaning","Security","Parking","Generator","CCTV","Gate / intercom","Pest control","Civil / leaks","Internet","Other");
    /** At most this many technicians get one issue, and this many automatic alerts leave one apartment per hour. */
    static final int PER_ISSUE=3,PER_HOUR=10,MAX_ATTEMPTS=3;
    private static final Logger LOG=LoggerFactory.getLogger(TechAlertService.class);
    private final Db db;
    private final WhatsAppGateway whatsapp;
    public TechAlertService(Db db,WhatsAppGateway whatsapp) {
        this.db=db;
        this.whatsapp=whatsapp;
    }
    public boolean ready() {
        return whatsapp.ready();
    }
    /**
     * Maps a vendor's stored service text to an issue category. Vendors saved before the dropdown have free text
     * ("Electrician", "Lift AMC", "Plumber"), so common words are recognised without changing the stored value.
     */
    public static String category(String service) {
        if(service==null)return "Other";
        String s=service.trim();
        for(String c:CATEGORIES)if(c.equalsIgnoreCase(s))return c;
        s=s.toLowerCase(Locale.ROOT);
        if(s.contains("lift")||s.contains("elevator"))return "Lift";
        if(s.contains("plumb"))return "Plumbing";
        if(s.contains("generator")||s.matches(".*\\bdg\\b.*")||s.contains("diesel"))return "Generator";
        if(s.contains("electric")||s.contains("power")||s.contains("wiring"))return "Power";
        if(s.contains("cctv")||s.contains("camera"))return "CCTV";
        if(s.contains("intercom")||s.contains("gate"))return "Gate / intercom";
        if(s.contains("pest"))return "Pest control";
        if(s.contains("water")||s.contains("tanker")||s.contains("motor")||s.contains("pump"))return "Water";
        if(s.contains("clean")||s.contains("housekeep")||s.contains("sweep"))return "Cleaning";
        if(s.contains("secur")||s.contains("guard")||s.contains("watchman"))return "Security";
        if(s.contains("civil")||s.contains("leak")||s.contains("mason")||s.contains("repair")||s.contains("carpent")||s.contains("paint"))return "Civil / leaks";
        if(s.contains("internet")||s.contains("wifi")||s.contains("wi-fi")||s.contains("broadband")||s.contains("cable"))return "Internet";
        if(s.contains("parking"))return "Parking";
        return "Other";
    }
    /** Indian 10-digit mobiles get the 91 country code; numbers already with a country code are kept. Null when not a mobile. */
    static String whatsappNumber(String phone) {
        if(phone==null)return null;
        String d=phone.replaceAll("[^0-9]","");
        if(d.startsWith("0")&&d.length()==11)d=d.substring(1);
        if(d.length()==10&&d.matches("[6-9][0-9]{9}"))return "91"+d;
        if(d.length()>=11&&d.length()<=15&&!d.startsWith("0"))return d;
        return null;
    }
    /** WhatsApp template values must be one line, without tabs or long runs of spaces. */
    static String clean(Object value,int max) {
        String s=value==null?"":value.toString().replaceAll("[\\r\\n\\t]+"," ").replaceAll(" {2,}"," ").trim();
        if(s.isEmpty())s="-";
        return s.length()>max?s.substring(0,max-1).trim()+"…":s;
    }
    /** Active vendors with a phone number whose type matches the category, in a stable order. */
    List<Map<String,Object>> technicians(UUID tenant,String issueCategory,boolean alertsOnly) {
        List<Map<String,Object>> out=new ArrayList<>();
        for(var v:db.rows("select id,name,category,phone,public,whatsapp_alerts from ap_contact where tenant_id=? and kind='VENDOR' and active=true and phone<>'' order by name,id",tenant)) {
            if(!category(String.valueOf(v.get("category"))).equalsIgnoreCase(String.valueOf(issueCategory)))continue;
            if(alertsOnly&&!Boolean.TRUE.equals(v.get("whatsappAlerts")))continue;
            out.add(v);
        }
        return out;
    }
    /**
     * The technician a flat member can call about this issue: the assigned vendor, otherwise the first matching one.
     * Residents only get a technician the Admin marked "Visible to residents".
     */
    public Map<String,Object> callable(Account a,Map<String,Object> ticket) {
        Object vendorId=ticket.get("vendorId");
        List<Map<String,Object>> candidates=new ArrayList<>();
        if(vendorId!=null)db.find("select id,name,category,phone,public from ap_contact where tenant_id=? and id=? and active=true and phone<>''",a.tenantId(),vendorId).ifPresent(candidates::add);
        candidates.addAll(technicians(a.tenantId(),String.valueOf(ticket.get("category")),false));
        for(var v:candidates) {
            if(!a.staff()&&!Boolean.TRUE.equals(v.get("public")))continue;
            return Map.of("name",v.get("name"),"phone",v.get("phone"),"type",category(String.valueOf(v.get("category"))));
        }
        return null;
    }
    /** When the Admin's technician alerts are on, the first active technician of the issue's type is assigned to a new issue. */
    public Map<String,Object> autoAssignee(UUID tenant,String issueCategory) {
        var settings=db.find("select tech_alerts from ap_settings where tenant_id=?",tenant);
        if(settings.isEmpty()||!Boolean.TRUE.equals(settings.get().get("techAlerts")))return null;
        var techs=technicians(tenant,issueCategory,false);
        return techs.isEmpty()?null:techs.get(0);
    }
    /**
     * Queues alerts for a ticket when the Admin has switched them on. Automatic alerts go once per technician per issue;
     * a manual "Send again" from staff queues a fresh one. Returns how many were queued.
     */
    @Transactional public int queue(Account a,UUID ticketId,boolean manual) {
        var settings=db.find("select tech_alerts from ap_settings where tenant_id=?",a.tenantId());
        if(settings.isEmpty()||!Boolean.TRUE.equals(settings.get().get("techAlerts"))) {
            if(manual)throw ApiError.conflict("Turn on WhatsApp alerts to technicians first (Vendors > WhatsApp alerts).");
            return 0;
        }
        if(!whatsapp.ready()) {
            if(manual)throw ApiError.conflict("WhatsApp sending is not set up on the server yet.");
            return 0;
        }
        var ticket=db.one("select id,category,status from ap_ticket where tenant_id=? and id=?",a.tenantId(),ticketId);
        if(Set.of("RESOLVED","CLOSED").contains(String.valueOf(ticket.get("status")))) {
            if(manual)throw ApiError.conflict("This issue is already resolved.");
            return 0;
        }
        var techs=technicians(a.tenantId(),String.valueOf(ticket.get("category")),true);
        if(techs.isEmpty()) {
            if(manual)throw ApiError.conflict("No active technician with WhatsApp alerts is saved for "+ticket.get("category")+".");
            return 0;
        }
        int queued=0;
        long lastHour=db.count("select count(*) from ap_tech_alert where tenant_id=? and created_at>now()-interval '1 hour'",a.tenantId());
        for(var t:techs.subList(0,Math.min(PER_ISSUE,techs.size()))) {
            String to=whatsappNumber(String.valueOf(t.get("phone")));
            if(to==null)continue;
            if(manual) {
                if(db.count("select count(*) from ap_tech_alert where tenant_id=? and ticket_id=? and contact_id=? and status='PENDING'",a.tenantId(),ticketId,t.get("id"))>0)continue;
            } else if(db.count("select count(*) from ap_tech_alert where tenant_id=? and ticket_id=? and contact_id=?",a.tenantId(),ticketId,t.get("id"))>0)continue;
            if(lastHour+queued>=PER_HOUR) {
                if(manual&&queued==0)throw ApiError.tooMany("Too many WhatsApp alerts this hour. Try again later.",900);
                break;
            }
            db.update("insert into ap_tech_alert(id,tenant_id,ticket_id,contact_id,phone,requested_by) values(?,?,?,?,?,?)",UUID.randomUUID(),a.tenantId(),ticketId,t.get("id"),to,a.actorId());
            queued++;
        }
        if(manual&&queued==0)throw ApiError.conflict("An alert is already waiting to be sent.");
        if(queued>0)db.audit(a.tenantId(),a.actorId(),"TECH_ALERT_QUEUED",ticketId,null,queued+" WhatsApp alert"+(queued==1?"":"s")+(manual?" (sent again)":""));
        return queued;
    }
    /** Alert history for staff on the issue page. Phone numbers are not repeated here. */
    public List<Map<String,Object>> history(UUID tenant,UUID ticketId) {
        return db.rows("select a.status,a.created_at,a.sent_at,a.error,c.name,c.category from ap_tech_alert a join ap_contact c on c.tenant_id=a.tenant_id and c.id=a.contact_id where a.tenant_id=? and a.ticket_id=? order by a.created_at desc limit 20",tenant,ticketId);
    }
    /** The values for the approved template, in order: {{1}}..{{7}}. */
    List<String> params(Map<String,Object> row) {
        String flat=null;
        if(row.get("flatLabel")!=null) {
            Object block=row.get("block");
            flat="Flat "+row.get("flatLabel")+(block==null||block.toString().isBlank()?"":", Block "+block);
        }
        String scope=String.valueOf(row.get("scope"));
        String area=scope.isBlank()||scope.equalsIgnoreCase("ALL")?"Common area":scope;
        // A private request is inside the flat; a building issue is in the shared area, reported from a flat.
        String where="COMPLAINT".equals(row.get("kind"))&&flat!=null?flat:area+(flat==null?"":" (reported from "+flat+")");
        String problem=row.get("title")+(row.get("description")==null||row.get("description").toString().isBlank()?"":": "+row.get("description"));
        String address=String.join(", ",java.util.stream.Stream.of(row.get("address"),row.get("city"),row.get("pincode")).filter(x->x!=null&&!x.toString().isBlank()).map(Object::toString).toList());
        String contact=row.get("adminName")==null?"Apartment Admin":row.get("adminName")+" (Admin) "+row.get("adminMobile");
        String priority=switch(String.valueOf(row.get("priority"))) {case "URGENT"->"Urgent";case "HIGH"->"High";default->"Normal";};
        return List.of(clean(row.get("category"),40),clean(row.get("apartment"),80),clean(where,80),clean(problem,300),priority,clean(address,200),clean(contact,100));
    }
    /**
     * A ready-to-send WhatsApp message the reporter (or staff) sends from their own phone (wa.me link), used while the
     * WhatsApp Business API is not set up. Null when the Admin switch is off, the issue is closed or nobody matches.
     * Residents only get a technician marked "Visible to residents"; otherwise the message goes to the Admin.
     */
    public Map<String,Object> share(Account a,UUID ticketId) {
        var settings=db.find("select tech_alerts from ap_settings where tenant_id=?",a.tenantId());
        if(settings.isEmpty()||!Boolean.TRUE.equals(settings.get().get("techAlerts")))return null;
        var row=db.find("select t.kind,t.category,t.title,t.description,t.priority,t.scope,t.status,t.vendor_id,f.label as flat_label,f.block,n.name as apartment,n.address,n.city,n.pincode,"
                +"r.name as reporter,(select u.name from ap_user u where u.tenant_id=t.tenant_id and u.role='ADMIN' and u.status='ACTIVE' order by u.created_at limit 1) as admin_name,"
                +"(select u.mobile from ap_user u where u.tenant_id=t.tenant_id and u.role='ADMIN' and u.status='ACTIVE' order by u.created_at limit 1) as admin_mobile "
                +"from ap_ticket t join ap_tenant n on n.id=t.tenant_id join ap_user r on r.tenant_id=t.tenant_id and r.id=t.created_by left join ap_flat f on f.tenant_id=t.tenant_id and f.id=t.flat_id where t.tenant_id=? and t.id=?",a.tenantId(),ticketId);
        if(row.isEmpty()||Set.of("RESOLVED","CLOSED").contains(String.valueOf(row.get().get("status"))))return null;
        var t=row.get();
        List<Map<String,Object>> candidates=new ArrayList<>();
        if(t.get("vendorId")!=null)db.find("select id,name,category,phone,public from ap_contact where tenant_id=? and id=? and active=true and phone<>''",a.tenantId(),t.get("vendorId")).ifPresent(candidates::add);
        candidates.addAll(technicians(a.tenantId(),String.valueOf(t.get("category")),true));
        String to=null,name=null,role=null;
        for(var v:candidates) {
            String n=whatsappNumber(String.valueOf(v.get("phone")));
            if(n==null)continue;
            if(!a.staff()&&!Boolean.TRUE.equals(v.get("public"))) {
                // Hidden technician: a resident's message goes to the Admin, who can pass it on.
                String admin=whatsappNumber(String.valueOf(t.get("adminMobile")));
                if(admin==null)continue;
                to=admin;name=String.valueOf(t.get("adminName"));role="Admin";
                break;
            }
            to=n;name=String.valueOf(v.get("name"));role=category(String.valueOf(v.get("category")));
            break;
        }
        if(to==null)return null;
        var p=params(t);
        String text="New "+p.get(0)+" issue at "+p.get(1)+"\nWhere: "+p.get(2)+"\nProblem: "+p.get(3)+"\nPriority: "+p.get(4)+"\nAddress: "+p.get(5)
                +"\nReported by: "+clean(t.get("reporter"),80)+"\nApartment contact: "+p.get(6)+"\nSent from ApartmentCare";
        return Map.of("to",to,"name",name,"role",role,"text",text);
    }
    /** Sends queued alerts. Called by the background job; one failing message never stops the others. */
    public int sendPending() {
        if(!whatsapp.ready())return 0;
        int sent=0;
        var rows=db.rows("select a.id,a.phone,a.attempts,t.kind,t.category,t.title,t.description,t.priority,t.scope,t.status as ticket_status,f.label as flat_label,f.block,"
                +"n.name as apartment,n.address,n.city,n.pincode,(select u.name from ap_user u where u.tenant_id=a.tenant_id and u.role='ADMIN' and u.status='ACTIVE' order by u.created_at limit 1) as admin_name,"
                +"(select u.mobile from ap_user u where u.tenant_id=a.tenant_id and u.role='ADMIN' and u.status='ACTIVE' order by u.created_at limit 1) as admin_mobile "
                +"from ap_tech_alert a join ap_ticket t on t.tenant_id=a.tenant_id and t.id=a.ticket_id join ap_tenant n on n.id=a.tenant_id left join ap_flat f on f.tenant_id=t.tenant_id and f.id=t.flat_id "
                +"where a.status='PENDING' order by a.created_at limit 20");
        for(var row:rows) {
            UUID id=(UUID)row.get("id");
            if(Set.of("RESOLVED","CLOSED").contains(String.valueOf(row.get("ticketStatus")))) {
                db.update("update ap_tech_alert set status='FAILED',error=? where id=? and status='PENDING'","Issue resolved before sending",id);
                continue;
            }
            // Claim the row first so a second server instance cannot send the same alert.
            if(db.update("update ap_tech_alert set attempts=attempts+1 where id=? and status='PENDING' and attempts=?",id,row.get("attempts"))==0)continue;
            int attempts=((Number)row.get("attempts")).intValue()+1;
            try {
                whatsapp.sendTemplate(String.valueOf(row.get("phone")),params(row));
                db.update("update ap_tech_alert set status='SENT',sent_at=now(),error=null where id=?",id);
                sent++;
            } catch(WhatsAppGateway.WhatsAppException e) {
                boolean stop=e.permanent()||attempts>=MAX_ATTEMPTS;
                db.update("update ap_tech_alert set status=?,error=? where id=?",stop?"FAILED":"PENDING",clean(e.getMessage(),200),id);
                LOG.warn("WhatsApp alert {} not sent (attempt {}): {}",id,attempts,e.getMessage());
            } catch(RuntimeException e) {
                db.update("update ap_tech_alert set status=?,error=? where id=?",attempts>=MAX_ATTEMPTS?"FAILED":"PENDING","Unexpected error",id);
                LOG.error("WhatsApp alert {} failed ({})",id,e.getClass().getSimpleName());
            }
        }
        return sent;
    }
}
