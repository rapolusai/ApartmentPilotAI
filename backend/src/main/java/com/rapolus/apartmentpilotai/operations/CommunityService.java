package com.rapolus.apartmentpilotai.operations;
import com.rapolus.apartmentpilotai.api.*;
import com.rapolus.apartmentpilotai.security.*;
import com.rapolus.apartmentpilotai.store.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.util.*;
import java.time.*;
@Service public class CommunityService {
    private final Db db;
    private final Commands commands;
    private final PasswordEncoder encoder;
    public CommunityService(Db db,Commands commands,PasswordEncoder encoder) {
        this.db=db;
        this.commands=commands;
        this.encoder=encoder;
    }
    public Map<String,Object> apartment(Account a) {
        return db.one("select id,name,city,address,pincode from ap_tenant where id=?",a.tenantId());
    }
    @Transactional public Object saveApartment(Account a,Map<String,Object> p) {
        a.requireAdmin();
        String name=V.text(p,"name",80);
        String city=V.text(p,"city",80),address=V.text(p,"address",300),pincode=V.text(p,"pincode",6);
        if(!pincode.matches("[0-9]{6}"))throw new IllegalArgumentException("Enter a 6-digit PIN code.");
        db.lockTenant(a.tenantId());
        db.update("update ap_tenant set name=?,city=?,address=?,pincode=? where id=?",name,city,address,pincode,a.tenantId());
        commands.audit(a,"APARTMENT_UPDATED",a.tenantId(),null,name);
        return apartment(a);
    }
    public List<Map<String,Object>> blocks(Account a) {
        a.requireAdmin();
        return db.rows("select b.id,b.name,count(f.id)::int as flat_count from ap_block b left join ap_flat f on f.tenant_id=b.tenant_id and f.block=b.name where b.tenant_id=? group by b.id,b.name order by b.name",a.tenantId());
    }
    @Transactional public Object saveBlock(Account a,UUID id,Map<String,Object> p) {
        a.requireAdmin();
        db.lockTenant(a.tenantId());
        Map<String,Object> command=new HashMap<>(p);
        if(id!=null)command.put("_blockId",id.toString());
        var previous=commands.previous(a,"BLOCK_SAVE",command);
        if(previous.isPresent())return db.one("select id,name from ap_block where tenant_id=? and id=?",a.tenantId(),previous.get());
        String name=V.text(p,"name",8).toUpperCase(Locale.ROOT);
        String before="New";
        if(id!=null)before=db.one("select name from ap_block where tenant_id=? and id=?",a.tenantId(),id).get("name").toString();
        if(db.count("select count(*) from ap_block where tenant_id=? and name=? and (?::uuid is null or id<>?::uuid)",a.tenantId(),name,id,id)>0)throw ApiError.conflict("This block already exists.");
        if(id==null) {
            id=UUID.randomUUID();
            db.update("insert into ap_block(id,tenant_id,name) values(?,?,?)",id,a.tenantId(),name);
        } else {
            db.update("update ap_block set name=? where tenant_id=? and id=?",name,a.tenantId(),id);
        }
        commands.remember(a,"BLOCK_SAVE",command,id);
        commands.audit(a,"BLOCK_SAVED",id,before,name);
        return Map.of("id",id,"name",name);
    }
    public List<Map<String,Object>> flats(Account a) {
        if(!a.staff())return db.rows("select id,label,block,floor,occupied,active from ap_flat where tenant_id=? and id=?",a.tenantId(),a.flatId());
        return db.rows("select f.id,f.label,f.block,f.floor,f.active,f.occupied,u.id as member_id,u.name,u.role,u.status from ap_flat f left join ap_user u on u.tenant_id=f.tenant_id and u.flat_id=f.id and u.status in ('ACTIVE','PENDING') where f.tenant_id=? order by regexp_replace(f.label,'[0-9]+$',''),coalesce(substring(f.label from '([0-9]+)$')::numeric,0),f.label",a.tenantId());
    }
    public Map<String,Object> flat(Account a,UUID id) {
        a.requireAdmin();
        return db.one("select f.id,f.label,f.block,f.floor,f.active,f.occupied,u.id as member_id,u.name,u.role,u.status from ap_flat f left join ap_user u on u.tenant_id=f.tenant_id and u.flat_id=f.id and u.status in ('ACTIVE','PENDING') where f.tenant_id=? and f.id=?",a.tenantId(),id);
    }
    /**
     * Saves the whole flat list from the setup grid in one transaction. Flats keep their internal id when their
     * label stays, so members, bills and payments stay attached. A flat left out of the list is deleted only when
     * nothing refers to it; otherwise it is marked inactive. A flat with a member can never be dropped.
     */
    @Transactional public Object saveFlats(Account a,Map<String,Object> p) {
        a.requireAdmin();
        db.lockTenant(a.tenantId());
        var prev=commands.previous(a,"FLATS_BULK",p);
        if(prev.isPresent())return Map.of("ok",true);
        var items=V.items(p,"flats",200);
        if(items.size()<5)throw new IllegalArgumentException("An apartment needs at least 5 flats.");
        Map<String,Map<String,Object>> wanted=new LinkedHashMap<>();
        for(var it:items) {
            String label=V.text(it,"label",20).toUpperCase(Locale.ROOT);
            if(!label.matches("[A-Z0-9][A-Z0-9 /-]{0,19}"))throw new IllegalArgumentException("Flat "+label+": use letters, numbers, - or /.");
            if(wanted.put(label,it)!=null)throw new IllegalArgumentException("Flat "+label+" appears twice.");
        }
        Set<String> blocks=new HashSet<>();
        for(var b:db.rows("select name from ap_block where tenant_id=?",a.tenantId()))blocks.add(b.get("name").toString());
        Map<String,Map<String,Object>> existing=new HashMap<>();
        for(var f:db.rows("select id,label from ap_flat where tenant_id=?",a.tenantId()))existing.put(f.get("label").toString(),f);
        // Leftovers first, so a removed label never collides with a new one.
        List<String> refs=flatReferences();
        int removed=0,deactivated=0;
        for(var e:existing.entrySet()) {
            if(wanted.containsKey(e.getKey()))continue;
            UUID id=UUID.fromString(e.getValue().get("id").toString());
            if(db.count("select count(*) from ap_user where tenant_id=? and flat_id=? and status in ('ACTIVE','PENDING')",a.tenantId(),id)>0)throw ApiError.conflict("Flat "+e.getKey()+" has a member. Keep it in the list.");
            boolean used=false;
            for(String r:refs)if(db.count(r,id)>0) {
                used=true;
                break;
            }
            if(used) {
                db.update("update ap_flat set active=false where id=? and tenant_id=?",id,a.tenantId());
                deactivated++;
            } else {
                db.update("delete from ap_flat where id=? and tenant_id=?",id,a.tenantId());
                removed++;
            }
        }
        int added=0,updated=0;
        for(var e:wanted.entrySet()) {
            var it=e.getValue();
            String block=V.text(it,"block",20).toUpperCase(Locale.ROOT);
            if(blocks.add(block))db.update("insert into ap_block(id,tenant_id,name) values(?,?,?)",UUID.randomUUID(),a.tenantId(),block);
            int floor=V.num(it,"floor",-5,150);
            boolean occupied=V.bool(it,"occupied",true);
            var old=existing.get(e.getKey());
            if(old==null) {
                db.update("insert into ap_flat(id,tenant_id,label,block,floor,active,occupied) values(?,?,?,?,?,true,?)",UUID.randomUUID(),a.tenantId(),e.getKey(),block,floor,occupied);
                added++;
            } else {
                db.update("update ap_flat set block=?,floor=?,occupied=?,active=true where id=? and tenant_id=?",block,floor,occupied,old.get("id"),a.tenantId());
                updated++;
            }
        }
        // Blocks left with no flats at all (for example the default "A" after renaming) are tidied away.
        db.update("delete from ap_block b where b.tenant_id=? and not exists(select 1 from ap_flat f where f.tenant_id=b.tenant_id and f.block=b.name)",a.tenantId());
        if(db.count("select count(*) from ap_flat where tenant_id=?",a.tenantId())>200)throw ApiError.conflict("This release supports up to 200 flats. Remove unused flats first.");
        commands.remember(a,"FLATS_BULK",p,a.tenantId());
        commands.audit(a,"FLATS_BULK_SAVED",a.tenantId(),null,"added "+added+", kept "+updated+", removed "+removed+", inactive "+deactivated);
        return Map.of("ok",true,"added",added,"kept",updated,"removed",removed,"inactive",deactivated);
    }
    /** Every table that points at a flat, read from the database catalog so new tables are never missed. */
    private List<String> flatReferences() {
        List<String> out=new ArrayList<>();
        for(var r:db.rows("select c.conrelid::regclass::text as tbl,a.attname as col from pg_constraint c cross join lateral unnest(c.conkey,c.confkey) as k(src,dst) join pg_attribute a on a.attrelid=c.conrelid and a.attnum=k.src join pg_attribute d on d.attrelid=c.confrelid and d.attnum=k.dst where c.contype='f' and c.confrelid='ap_flat'::regclass and d.attname='id'")) {
            String t=r.get("tbl").toString(),col=r.get("col").toString();
            if(!t.matches("[a-z_][a-z0-9_.]*")||!col.matches("[a-z_][a-z0-9_]*"))continue;
            out.add("select count(*) from "+t+" where "+col+"=?");
        }
        return out;
    }
    @Transactional public Object saveFlat(Account a,UUID id,Map<String,Object> p) {
        p=Commands.scoped(p,id);
        a.requireAdmin();
        db.lockTenant(a.tenantId());
        var prev=commands.previous(a,"FLAT_SAVE",p);
        if(prev.isPresent())return Map.of("id",prev.get());
        boolean active=V.bool(p,"active",true),occupied=V.bool(p,"occupied",true);
        String label=V.text(p,"label",20).toUpperCase(Locale.ROOT),block=V.text(p,"block",20).toUpperCase(Locale.ROOT);
        db.one("select id from ap_block where tenant_id=? and name=?",a.tenantId(),block);
        int floor=V.num(p,"floor",-5,150);
        long count=db.count("select count(*) from ap_flat where tenant_id=?",a.tenantId());
        if(id==null) {
            if(count>=200)throw ApiError.conflict("This release supports up to 200 flats.");
            id=UUID.randomUUID();
            db.update("insert into ap_flat(id,tenant_id,label,block,floor,active,occupied) values(?,?,?,?,?,?,?)",id,a.tenantId(),label,block,floor,active,occupied);
        } else {
            commands.flat(a,id);
            if(!active&&db.count("select count(*) from ap_user where tenant_id=? and flat_id=? and status in ('ACTIVE','PENDING')",a.tenantId(),id)>0)throw ApiError.conflict("End the current flat account before deactivating its flat.");
            db.update("update ap_flat set label=?,block=?,floor=?,active=?,occupied=? where id=? and tenant_id=?",label,block,floor,active,occupied,id,a.tenantId());
        }
        commands.remember(a,"FLAT_SAVE",p,id);
        commands.audit(a,"FLAT_SAVED",id,null,label);
        return Map.of("id",id);
    }
    public List<Map<String,Object>> directory(Account a) {
        var rows=db.rows("select u.id,u.flat_id,u.name,u.mobile,u.role,u.status,u.resident_type,f.label as flat_label,'ACCOUNT' as source from ap_user u left join ap_flat f on f.id=u.flat_id where u.tenant_id=? and u.status='ACTIVE' union all select m.id,m.flat_id,m.name,m.mobile,'RESIDENT','INVITED',m.resident_type,f.label,'RECORD' from ap_member_record m join ap_flat f on f.id=m.flat_id where m.tenant_id=? and m.active=true order by name",a.tenantId(),a.tenantId());
        for(var r:rows)if(!a.role().equals("ADMIN")&&!Objects.equals(r.get("id"),a.id()))r.remove("mobile");
        return rows;
    }
    @Transactional public Object memberRecord(Account a,UUID id,Map<String,Object> p) {
        p=Commands.scoped(p,id);
        a.requireAdmin();
        db.lockTenant(a.tenantId());
        var old=commands.previous(a,"MEMBER_RECORD",p);
        if(old.isPresent())return Map.of("id",old.get());
        UUID flat=V.id(p,"flatId");
        commands.flat(a,flat);
        String name=V.text(p,"name",80),mobile=V.opt(p,"mobile",10),type=V.choice(p,"residentType","OWNER","TENANT");
        if(!mobile.isEmpty()&&!mobile.matches("[6-9][0-9]{9}"))throw new IllegalArgumentException("Mobile must contain ten digits.");
        if(id==null) {
            id=UUID.randomUUID();
            db.update("insert into ap_member_record(id,tenant_id,flat_id,name,mobile,resident_type) values(?,?,?,?,?,?)",id,a.tenantId(),flat,name,mobile,type);
        } else {
            db.one("select id from ap_member_record where tenant_id=? and id=?",a.tenantId(),id);
            db.update("update ap_member_record set name=?,mobile=?,resident_type=?,active=? where id=? and tenant_id=?",name,mobile,type,V.bool(p,"active",true),id,a.tenantId());
        }
        commands.remember(a,"MEMBER_RECORD",p,id);
        commands.audit(a,"MEMBER_RECORD_SAVED",id,null,"Directory record only; no account access");
        return Map.of("id",id);
    }
    private static final Set<String> EMERGENCY_NUMBERS=Set.of("100","101","102","108","112","1091","1098","1930");
    /** Mobile/landline/toll-free numbers have 8-15 digits; short codes are limited to public emergency lines. */
    static boolean validPhone(String phone) {
        if(!phone.matches("[+0-9 ()-]{3,20}"))return false;
        String digits=phone.replaceAll("[^0-9]","");
        return digits.length()>=8&&digits.length()<=15||EMERGENCY_NUMBERS.contains(digits);
    }
    @Transactional public Object changeRole(Account a,UUID id,Map<String,Object> p) {
        a.requireAdmin();
        db.lockTenant(a.tenantId());
        if(a.id().equals(id))throw ApiError.conflict("Use another Admin to change your access.");
        String role=V.choice(p,"role","ADMIN","TREASURER","RESIDENT");
        var u=db.one("select role,flat_id from ap_user where tenant_id=? and id=? and status='ACTIVE'",a.tenantId(),id);
        if(role.equals("RESIDENT")&&u.get("flatId")==null)throw ApiError.conflict("A resident must have an assigned flat.");
        if(!role.equals("ADMIN"))keepAnAdmin(a,id,u);
        db.update("update ap_user set role=? where tenant_id=? and id=?",role,a.tenantId(),id);
        db.update("delete from ap_session where user_id=?",id);
        commands.audit(a,"ROLE_CHANGED",id,u.get("role").toString(),role);
        return Map.of("ok",true);
    }
    // Checked under the tenant lock: two Admins demoting each other at once must not leave the apartment with none.
    private void keepAnAdmin(Account a,UUID target,Map<String,Object> u) {
        if("ADMIN".equals(u.get("role"))&&db.count("select count(*) from ap_user where tenant_id=? and role='ADMIN' and status='ACTIVE' and id<>?",a.tenantId(),target)==0)throw ApiError.conflict("This is the last active Admin of the apartment. Make another member Admin first.");
    }
    @Transactional public Object endAccess(Account a,UUID id,Map<String,Object> p) {
        a.requireAdmin();
        db.lockTenant(a.tenantId());
        if(a.id().equals(id))throw ApiError.conflict("You cannot end your own Admin access.");
        String reason=V.text(p,"reason",300);
        var u=db.one("select role,flat_id from ap_user where tenant_id=? and id=? and status='ACTIVE'",a.tenantId(),id);
        keepAnAdmin(a,id,u);
        db.update("update ap_user set status='DISABLED',rejection_reason=? where tenant_id=? and id=?",reason,a.tenantId(),id);
        db.update("delete from ap_session where user_id=?",id);
        commands.audit(a,"ACCESS_ENDED",id,"Active",reason);
        return Map.of("ok",true,"message","Old access ended. Invite and verify the new resident; flat bills stay with the flat.");
    }
    /** The flat an Admin or Treasurer lives in (or none). One login per flat still holds: a flat already held by
     * someone else cannot be chosen. Bills stay with the flat, so changing it later moves no money. */
    public Map<String,Object> myFlat(Account a) {
        a.requireStaff();
        var row=db.one("select u.flat_id,f.label as flat_label from ap_user u left join ap_flat f on f.tenant_id=u.tenant_id and f.id=u.flat_id where u.tenant_id=? and u.id=?",a.tenantId(),a.id());
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("flatId",row.get("flatId"));
        out.put("flatLabel",row.get("flatLabel"));
        out.put("choices",db.rows("select f.id,f.label,f.block from ap_flat f where f.tenant_id=? and f.active=true and not exists(select 1 from ap_user u where u.tenant_id=f.tenant_id and u.flat_id=f.id and u.status in ('ACTIVE','PENDING') and u.id<>?) order by regexp_replace(f.label,'[0-9]+$',''),coalesce(substring(f.label from '([0-9]+)$')::numeric,0),f.label",a.tenantId(),a.id()));
        return out;
    }
    @Transactional public Map<String,Object> setMyFlat(Account a,Map<String,Object> p) {
        a.requireStaff();
        if(a.system())throw ApiError.forbidden();
        db.lockTenant(a.tenantId());
        UUID flat=V.optionalId(p,"flatId");
        var before=db.one("select u.flat_id,f.label as flat_label from ap_user u left join ap_flat f on f.tenant_id=u.tenant_id and f.id=u.flat_id where u.tenant_id=? and u.id=?",a.tenantId(),a.id());
        if(Objects.equals(flat==null?null:flat.toString(),before.get("flatId")==null?null:before.get("flatId").toString()))return myFlat(a);
        String label=null;
        if(flat!=null) {
            var f=db.find("select label,active from ap_flat where tenant_id=? and id=?",a.tenantId(),flat).orElseThrow(ApiError::missing);
            if(!Boolean.TRUE.equals(f.get("active")))throw ApiError.conflict("This flat is not active. Choose another flat.");
            var holder=db.find("select name from ap_user where tenant_id=? and flat_id=? and status in ('ACTIVE','PENDING') and id<>? limit 1",a.tenantId(),flat,a.id());
            if(holder.isPresent())throw ApiError.conflict("Flat "+f.get("label")+" already has an account ("+holder.get().get("name")+"). Choose your own flat.");
            label=f.get("label").toString();
        }
        db.update("update ap_user set flat_id=? where tenant_id=? and id=?",flat,a.tenantId(),a.id());
        commands.audit(a,"MY_FLAT_CHANGED",a.id(),before.get("flatLabel")==null?"No flat":before.get("flatLabel").toString(),label==null?"No flat":label);
        return myFlat(a);
    }
    @Transactional public Object profile(Account a,Map<String,Object> p) {
        String name=V.text(p,"name",80),email=V.opt(p,"email",120);
        if(!email.isBlank()&&!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))throw new IllegalArgumentException("Invalid email.");
        db.update("update ap_user set name=?,email=? where id=? and tenant_id=?",name,email,a.id(),a.tenantId());
        commands.audit(a,"PROFILE_UPDATED",a.id(),null,"Profile updated");
        return Map.of("name",name,"email",email);
    }
    @Transactional public Object changePin(Account a,Map<String,Object> p) {
        String current=V.text(p,"currentPin",6),next=V.text(p,"newPin",6);
        PinPolicy.requireNew(next);
        var u=db.one("select pin_hash from ap_user where id=? and tenant_id=? for update",a.id(),a.tenantId());
        if(!encoder.matches(current,u.get("pinHash").toString()))throw new ApiError(org.springframework.http.HttpStatus.BAD_REQUEST,"Current PIN is incorrect.");
        db.update("update ap_user set pin_hash=? where id=?",encoder.encode(next),a.id());
        db.update("delete from ap_session where user_id=?",a.id());
        commands.audit(a,"PIN_CHANGED",a.id(),null,"Sessions revoked");
        return Map.of("signInAgain",true);
    }
    public List<Map<String,Object>> committee(Account a) {
        return db.rows("select c.*,f.label as flat_label from ap_committee c left join ap_flat f on f.id=c.flat_id where c.tenant_id=?"+(a.staff()?"":" and c.public=true and c.active=true")+" order by c.title",a.tenantId());
    }
    @Transactional public Object saveCommittee(Account a,UUID id,Map<String,Object> p) {
        p=Commands.scoped(p,id);
        a.requireAdmin();
        db.lockTenant(a.tenantId());
        var old=commands.previous(a,"COMMITTEE",p);
        if(old.isPresent())return Map.of("id",old.get());
        UUID flat=V.optionalId(p,"flatId");
        if(flat!=null)commands.flat(a,flat);
        String name=V.text(p,"name",80),title=V.text(p,"title",60);
        LocalDate start=V.date(p,"startOn"),end=V.optionalDate(p,"endOn");
        if(end!=null&&end.isBefore(start))throw new IllegalArgumentException("Term end cannot precede its start.");
        if(id==null) {
            id=UUID.randomUUID();
            db.update("insert into ap_committee(id,tenant_id,name,title,flat_id,start_on,end_on,public,active) values(?,?,?,?,?,?,?,?,?)",id,a.tenantId(),name,title,flat,V.sql(start),V.sql(end),V.bool(p,"public",true),V.bool(p,"active",true));
        } else {
            db.one("select id from ap_committee where id=? and tenant_id=?",id,a.tenantId());
            db.update("update ap_committee set name=?,title=?,flat_id=?,start_on=?,end_on=?,public=?,active=? where id=? and tenant_id=?",name,title,flat,V.sql(start),V.sql(end),V.bool(p,"public",true),V.bool(p,"active",true),id,a.tenantId());
        }
        commands.remember(a,"COMMITTEE",p,id);
        commands.audit(a,"COMMITTEE_SAVED",id,null,title+"; no application permission change");
        return Map.of("id",id);
    }
    public List<Map<String,Object>> contacts(Account a,String kind) {
        if(!Set.of("VENDOR","CONTACT").contains(kind))throw new IllegalArgumentException("Invalid contact type.");
        var rows=db.rows("select * from ap_contact where tenant_id=? and kind=?"+(a.staff()?"":" and public=true and active=true")+" order by name",a.tenantId(),kind);
        // The issue category this vendor answers (older vendors have free-text service names).
        if(kind.equals("VENDOR"))rows.forEach(r->r.put("issueCategory",TechAlertService.category(String.valueOf(r.get("category")))));
        return rows;
    }
    @Transactional public Object saveContact(Account a,UUID id,Map<String,Object> p) {
        p=Commands.scoped(p,id);
        a.requireStaff();
        db.lockTenant(a.tenantId());
        var old=commands.previous(a,"CONTACT",p);
        if(old.isPresent())return Map.of("id",old.get());
        String kind=V.choice(p,"kind","VENDOR","CONTACT"),name=V.text(p,"name",100),category=V.text(p,"category",40),phone=V.opt(p,"phone",20),notes=V.opt(p,"notes",500);
        if(!phone.isBlank()&&!validPhone(phone))throw new IllegalArgumentException("Enter a valid phone number (8 to 15 digits, or an emergency number such as 100, 101, 108 or 112).");
        LocalDate amc=V.optionalDate(p,"amcEnd");
        if(id==null) {
            id=UUID.randomUUID();
            db.update("insert into ap_contact(id,tenant_id,kind,name,category,phone,notes,public,active,amc_end,whatsapp_alerts) values(?,?,?,?,?,?,?,?,?,?,?)",id,a.tenantId(),kind,name,category,phone,notes,V.bool(p,"public",true),V.bool(p,"active",true),V.sql(amc),V.bool(p,"whatsappAlerts",true));
        } else {
            db.one("select id from ap_contact where tenant_id=? and id=?",a.tenantId(),id);
            db.update("update ap_contact set kind=?,name=?,category=?,phone=?,notes=?,public=?,active=?,amc_end=? where id=? and tenant_id=?",kind,name,category,phone,notes,V.bool(p,"public",true),V.bool(p,"active",true),V.sql(amc),id,a.tenantId());
            // Older app versions do not send the switch; only change it when it is sent.
            if(p.containsKey("whatsappAlerts"))db.update("update ap_contact set whatsapp_alerts=? where id=? and tenant_id=?",V.bool(p,"whatsappAlerts",true),id,a.tenantId());
        }
        commands.remember(a,"CONTACT",p,id);
        commands.audit(a,"CONTACT_SAVED",id,null,name);
        return Map.of("id",id);
    }
}
