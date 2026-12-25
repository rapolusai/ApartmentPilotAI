package com.rapolus.apartmentpilotai;
import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rapolus.apartmentpilotai.operations.TechAlertService;
import com.rapolus.apartmentpilotai.store.Db;
import com.rapolus.apartmentpilotai.whatsapp.WhatsAppGateway;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
/**
 * Technician WhatsApp alerts end to end against a disposable PostgreSQL (APT_TEST_DB_URL), with a fake WhatsApp
 * gateway that records messages instead of calling Meta. The background job is off; the test drives sendPending().
 */
@EnabledIfEnvironmentVariable(named="APT_TEST_DB_URL",matches=".+")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.local-registration-enabled=true","app.billing-job-enabled=false","app.cleanup-enabled=false","app.whatsapp.enabled=false"})
class TechAlertIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",()->System.getenv("APT_TEST_DB_URL"));
        r.add("app.setup-enforced",()->"false");
        r.add("spring.datasource.username",()->Optional.ofNullable(System.getenv("APT_TEST_DB_USER")).orElse("postgres"));
        r.add("spring.datasource.password",()->Optional.ofNullable(System.getenv("APT_TEST_DB_PASSWORD")).orElse(""));
        byte[] inviteKey=new byte[32];
        new java.security.SecureRandom().nextBytes(inviteKey);
        r.add("app.invite-display-key",()->Base64.getEncoder().encodeToString(inviteKey));
    }
    record Sent(String to,List<String> params) {
    }
    static final List<Sent> SENT=new CopyOnWriteArrayList<>();
    static volatile boolean ready=true;
    static volatile RuntimeException failNext;
    @TestConfiguration static class FakeWhatsApp {
        @Bean @Primary WhatsAppGateway fakeWhatsApp() {
            return new WhatsAppGateway() {
                public boolean ready() {
                    return ready;
                }
                public void sendTemplate(String to,List<String> params) {
                    RuntimeException f=failNext;
                    if(f!=null) {
                        failNext=null;
                        throw f;
                    }
                    SENT.add(new Sent(to,params));
                }
            };
        }
    }
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final HttpClient HTTP=HttpClient.newHttpClient();
    private static final String CLIENT_IP="10.78."+ThreadLocalRandom.current().nextInt(256)+"."+ThreadLocalRandom.current().nextInt(256);
    @LocalServerPort int port;
    @Autowired Db db;
    @Autowired TechAlertService alerts;
    record Res(int status,JsonNode body) {
    }
    @BeforeEach void reset() {
        SENT.clear();
        ready=true;
        failNext=null;
        // Earlier tests may leave queued rows; this suite checks only its own apartment's messages.
        db.update("update ap_tech_alert set status='FAILED' where status='PENDING'");
    }
    private Res call(String method,String path,Object body,String token) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).header("Accept","application/json").header("X-Forwarded-For",CLIENT_IP);
        if(token!=null)b.header("Authorization","Bearer "+token);
        if(body!=null)b.header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        else b.method(method,HttpRequest.BodyPublishers.noBody());
        var r=HTTP.send(b.build(),HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(),r.body().isEmpty()?JSON.createObjectNode():JSON.readTree(r.body()));
    }
    private static String mobile() {
        return "9"+String.format("%09d",ThreadLocalRandom.current().nextLong(1_000_000_000L));
    }
    private static String key() {
        return UUID.randomUUID().toString();
    }
    private record Admin(String token,UUID tenant,String mobile) {
    }
    private Admin register() throws Exception {
        String m=mobile();
        var r=call("POST","/auth/register",Map.of("name","Ravi Admin","mobile",m,"pin","482915","apartmentName","Green Meadows "+key().substring(0,4),"city","Hyderabad","address","Plot 12, Kondapur","pinCode","500084","flats",5),null);
        assertEquals(200,r.status(),r.body().toString());
        return new Admin(r.body().get("token").asText(),UUID.fromString(r.body().get("account").get("tenantId").asText()),m);
    }
    private String resident(Admin admin,String flat) throws Exception {
        String code=call("POST","/invites",Map.of("requestKey",key()),admin.token()).body().get("code").asText();
        String phone=mobile();
        assertEquals(200,call("POST","/auth/join",Map.of("invite",code,"flatLabel",flat,"name","Synthetic Resident","mobile",phone,"pin","739104","residentType","OWNER"),null).status());
        String id=db.one("select id from ap_user where mobile=?",phone).get("id").toString();
        assertEquals(200,call("POST","/members/"+id+"/approve",Map.of("verified",true),admin.token()).status());
        return call("POST","/auth/login",Map.of("mobile",phone,"pin","739104","role","RESIDENT"),null).body().get("token").asText();
    }
    private String vendor(Admin admin,String name,String category,String phone,boolean visible,boolean alertsOn) throws Exception {
        var r=call("POST","/ops/contacts",Map.of("kind","VENDOR","name",name,"category",category,"phone",phone,"public",visible,"active",true,"whatsappAlerts",alertsOn,"requestKey",key()),admin.token());
        assertEquals(200,r.status(),r.body().toString());
        return r.body().get("id").asText();
    }
    private String issue(String token,String category,String title) throws Exception {
        var r=call("POST","/ops/tickets",Map.of("kind","ISSUE","title",title,"category",category,"scope","ALL","description","Stuck on\n3rd floor","priority","URGENT","requestKey",key()),token);
        assertEquals(200,r.status(),r.body().toString());
        return r.body().get("id").asText();
    }
    private void alertsOn(Admin admin,boolean on) throws Exception {
        var r=call("POST","/ops/settings/alerts",Map.of("techAlerts",on),admin.token());
        assertEquals(200,r.status(),r.body().toString());
    }
    @Test void residentIssueSendsWhatsAppToMatchingTechnicianOnlyWhenAdminTurnedItOn() throws Exception {
        var admin=register();
        String resident=resident(admin,"A-101");
        vendor(admin,"Suresh Lifts","Lift","98480 12345",true,true);
        vendor(admin,"Ramesh Electric","Electrician",  "9000000001",true,true);
        // Switch off (default): nothing is queued.
        assertFalse(call("GET","/ops/settings",null,admin.token()).body().get("techAlerts").asBoolean());
        String offTicket=issue(resident,"Lift","Lift not working");
        alerts.sendPending();
        assertEquals(0,SENT.size());
        assertEquals("OPEN",call("GET","/ops/tickets/"+offTicket,null,admin.token()).body().get("status").asText(),"No auto-assign while alerts are off");
        alertsOn(admin,true);
        String ticket=issue(resident,"Lift","Lift stopped again");
        assertEquals(1,db.count("select count(*) from ap_tech_alert where ticket_id=?::uuid",ticket));
        assertEquals(1,alerts.sendPending());
        assertEquals(1,SENT.size());
        var sent=SENT.get(0);
        assertEquals("919848012345",sent.to());
        assertEquals("Lift",sent.params().get(0));
        assertTrue(sent.params().get(1).startsWith("Green Meadows"));
        assertEquals("Common area (reported from Flat A-101, Block A)",sent.params().get(2));
        assertEquals("Lift stopped again: Stuck on 3rd floor",sent.params().get(3),"Template values are one line");
        assertEquals("Urgent",sent.params().get(4));
        assertEquals("Plot 12, Kondapur, Hyderabad, 500084",sent.params().get(5));
        assertEquals("Ravi Admin (Admin) "+admin.mobile(),sent.params().get(6));
        for(String p:sent.params())assertFalse(p.contains("\n"));
        // Staff see the history; the resident sees only that the technician was alerted.
        var staffView=call("GET","/ops/tickets/"+ticket,null,admin.token()).body();
        assertEquals("ASSIGNED",staffView.get("status").asText(),"Matching technician is assigned automatically");
        assertEquals("Suresh Lifts",staffView.get("vendorName").asText());
        assertEquals("SENT",staffView.get("techAlerts").get(0).get("status").asText());
        assertEquals("Suresh Lifts",staffView.get("techAlerts").get(0).get("name").asText());
        var residentView=call("GET","/ops/tickets/"+ticket,null,resident).body();
        assertTrue(residentView.get("technicianAlerted").asBoolean());
        assertNull(residentView.get("techAlerts"));
        assertEquals("98480 12345",residentView.get("technician").get("phone").asText(),"Call button for a visible technician");
        // A Power issue matches the free-text "Electrician" vendor saved before the dropdown.
        issue(resident,"Power","No power in corridor");
        alerts.sendPending();
        assertEquals("919000000001",SENT.get(1).to());
        // Off again: no more alerts.
        alertsOn(admin,false);
        issue(resident,"Lift","Lift noise");
        alerts.sendPending();
        assertEquals(2,SENT.size());
    }
    @Test void hiddenOrSwitchedOffTechnicianRules() throws Exception {
        var admin=register();
        String resident=resident(admin,"A-102");
        alertsOn(admin,true);
        vendor(admin,"Hidden Plumber","Plumbing","9111111111",false,true);
        vendor(admin,"Quiet Plumber","Plumbing","9222222222",true,false);
        String ticket=issue(resident,"Plumbing","Pipe burst");
        alerts.sendPending();
        assertEquals(List.of("919111111111"),SENT.stream().map(Sent::to).toList(),"Only the vendor with alerts on gets WhatsApp");
        var residentView=call("GET","/ops/tickets/"+ticket,null,resident).body();
        assertEquals("9222222222",residentView.get("technician").get("phone").asText(),"Residents only get a technician visible to residents");
        assertEquals("9111111111",call("GET","/ops/tickets/"+ticket,null,admin.token()).body().get("technician").get("phone").asText());
        // No technician for the category: the issue still saves and nothing is sent.
        issue(resident,"CCTV","Camera off");
        alerts.sendPending();
        assertEquals(1,SENT.size());
    }
    @Test void residentsCannotToggleOrResendAndAdminCanSendAgain() throws Exception {
        var admin=register();
        String resident=resident(admin,"A-103");
        assertEquals(403,call("POST","/ops/settings/alerts",Map.of("techAlerts",true),resident).status());
        vendor(admin,"Suresh Lifts","Lift","9848012345",true,true);
        String before=issue(resident,"Lift","Lift down");
        assertEquals(409,call("POST","/ops/tickets/"+before+"/alert",null,admin.token()).status(),"Send again asks to turn alerts on first");
        alertsOn(admin,true);
        String ticket=issue(resident,"Lift","Lift down again");
        alerts.sendPending();
        assertEquals(403,call("POST","/ops/tickets/"+ticket+"/alert",null,resident).status());
        var again=call("POST","/ops/tickets/"+ticket+"/alert",null,admin.token());
        assertEquals(200,again.status(),again.body().toString());
        assertEquals(1,again.body().get("queued").asInt());
        assertEquals(409,call("POST","/ops/tickets/"+ticket+"/alert",null,admin.token()).status(),"No duplicate while one is waiting");
        alerts.sendPending();
        assertEquals(2,SENT.size());
    }
    @Test void failuresRetryThenStopAndServerNotReadyQueuesNothing() throws Exception {
        var admin=register();
        alertsOn(admin,true);
        vendor(admin,"Suresh Lifts","Lift","9848012345",true,true);
        String ticket=issue(admin.token(),"Lift","Lift down");
        failNext=new WhatsAppGateway.WhatsAppException("HTTP 500",false);
        alerts.sendPending();
        assertEquals("PENDING",db.one("select status from ap_tech_alert where ticket_id=?::uuid",ticket).get("status"));
        alerts.sendPending();
        assertEquals("SENT",db.one("select status from ap_tech_alert where ticket_id=?::uuid",ticket).get("status"));
        String bad=issue(admin.token(),"Lift","Lift door");
        failNext=new WhatsAppGateway.WhatsAppException("HTTP 400, code 131026",true);
        alerts.sendPending();
        var row=db.one("select status,error from ap_tech_alert where ticket_id=?::uuid",bad);
        assertEquals("FAILED",row.get("status"));
        assertTrue(row.get("error").toString().contains("131026"));
        ready=false;
        String none=issue(admin.token(),"Lift","Lift light");
        assertEquals(0,db.count("select count(*) from ap_tech_alert where ticket_id=?::uuid",none));
        assertFalse(call("GET","/ops/settings",null,admin.token()).body().get("whatsappReady").asBoolean());
    }
    @Test void reporterGetsReadyWhatsAppMessageForTheirOwnPhone() throws Exception {
        var admin=register();
        String resident=resident(admin,"A-104");
        vendor(admin,"Suresh Lifts","Lift","98480 12345",true,true);
        vendor(admin,"Hidden Plumber","Plumbing","9111111111",false,true);
        ready=false; // WhatsApp Business API not set up: the share link is the way to send.
        var off=call("POST","/ops/tickets",Map.of("kind","ISSUE","title","Lift down","category","Lift","scope","ALL","description","x","priority","NORMAL","requestKey",key()),resident).body();
        assertNull(off.get("whatsappShare"),"Admin switch off: no WhatsApp");
        alertsOn(admin,true);
        var created=call("POST","/ops/tickets",Map.of("kind","ISSUE","title","Lift stuck","category","Lift","scope","ALL","description","Stuck on 3rd floor","priority","URGENT","requestKey",key()),resident).body();
        var share=created.get("whatsappShare");
        assertEquals("919848012345",share.get("to").asText());
        assertEquals("Suresh Lifts",share.get("name").asText());
        String text=share.get("text").asText();
        assertTrue(text.startsWith("New Lift issue at Green Meadows"),text);
        assertTrue(text.contains("Problem: Lift stuck: Stuck on 3rd floor"),text);
        assertTrue(text.contains("Reported by: Synthetic Resident"),text);
        assertTrue(text.contains("Apartment contact: Ravi Admin (Admin) "+admin.mobile()),text);
        assertEquals("919848012345",call("GET","/ops/tickets/"+created.get("id").asText(),null,resident).body().get("whatsappShare").get("to").asText());
        // Hidden technician: the resident's message goes to the Admin; staff still get the technician.
        var plumbing=call("POST","/ops/tickets",Map.of("kind","ISSUE","title","Leak","category","Plumbing","scope","ALL","description","x","priority","NORMAL","requestKey",key()),resident).body();
        assertEquals("91"+admin.mobile(),plumbing.get("whatsappShare").get("to").asText());
        assertEquals("Admin",plumbing.get("whatsappShare").get("role").asText());
        assertEquals("919111111111",call("GET","/ops/tickets/"+plumbing.get("id").asText(),null,admin.token()).body().get("whatsappShare").get("to").asText());
        // Once WhatsApp Business is set up the server sends by itself, so the app no longer asks anyone to send.
        ready=true;
        var auto=call("POST","/ops/tickets",Map.of("kind","ISSUE","title","Lift again","category","Lift","scope","ALL","description","x","priority","NORMAL","requestKey",key()),resident).body();
        assertNull(auto.get("whatsappShare"),"API ready: sent automatically, the app must not open WhatsApp after saving");
        assertEquals(1,db.count("select count(*) from ap_tech_alert where ticket_id=?::uuid",auto.get("id").asText()));
        // The optional button on the issue page stays.
        assertEquals("919848012345",call("GET","/ops/tickets/"+auto.get("id").asText(),null,resident).body().get("whatsappShare").get("to").asText());
    }
    @Test void hourlyCapStopsFloods() throws Exception {
        var admin=register();
        alertsOn(admin,true);
        vendor(admin,"Suresh Lifts","Lift","9848012345",true,true);
        for(int i=0;i<12;i++)issue(admin.token(),"Lift","Lift issue "+i);
        assertEquals(10,db.count("select count(*) from ap_tech_alert where tenant_id=?",admin.tenant()));
    }
}
