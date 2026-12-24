package com.rapolus.apartmentpilotai.whatsapp;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
/**
 * WhatsApp Business Cloud API (Meta, direct, no reseller). The access token lives only in the server environment
 * (APP_WHATSAPP_TOKEN), never in the app or in git. Business-initiated messages must use a template Meta has approved.
 */
@Component public class MetaWhatsAppGateway implements WhatsAppGateway {
    private final ObjectMapper json=new ObjectMapper();
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final boolean enabled;
    private final String token,phoneNumberId,template,language,apiVersion;
    public MetaWhatsAppGateway(@Value("${app.whatsapp.enabled:false}")boolean enabled,@Value("${app.whatsapp.token:}")String token,
            @Value("${app.whatsapp.phone-number-id:}")String phoneNumberId,@Value("${app.whatsapp.template:apartmentcare_issue_alert}")String template,
            @Value("${app.whatsapp.language:en}")String language,@Value("${app.whatsapp.api-version:v23.0}")String apiVersion) {
        this.enabled=enabled;
        this.token=token==null?"":token.trim();
        this.phoneNumberId=phoneNumberId==null?"":phoneNumberId.trim();
        this.template=template;
        this.language=language;
        this.apiVersion=apiVersion;
    }
    @Override public boolean ready() {
        return enabled&&!token.isEmpty()&&phoneNumberId.matches("[0-9]{5,20}");
    }
    @Override public void sendTemplate(String to,List<String> bodyParams) {
        if(!ready())throw new WhatsAppException("WhatsApp is not set up on the server",true);
        List<Map<String,Object>> params=new ArrayList<>();
        for(String p:bodyParams)params.add(Map.of("type","text","text",p));
        Map<String,Object> body=Map.of("messaging_product","whatsapp","recipient_type","individual","to",to,"type","template",
                "template",Map.of("name",template,"language",Map.of("code",language),"components",List.of(Map.of("type","body","parameters",params))));
        HttpResponse<String> response;
        try {
            response=http.send(HttpRequest.newBuilder(URI.create("https://graph.facebook.com/"+apiVersion+"/"+phoneNumberId+"/messages"))
                    .timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+token).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WhatsAppException("Interrupted",false);
        } catch(Exception e) {
            throw new WhatsAppException("Could not reach WhatsApp ("+e.getClass().getSimpleName()+")",false);
        }
        int status=response.statusCode();
        if(status>=200&&status<300)return;
        String code="";
        try {
            JsonNode error=json.readTree(response.body()).path("error");
            code=error.path("code").asText("");
        } catch(Exception ignored) {
            // Keep the HTTP status only.
        }
        // 429, 5xx and Meta throttling codes are worth retrying; anything else (bad number, template, token) is not.
        boolean retry=status==429||status>=500||Set.of("4","80007","130429","131000","131016","131048","131056").contains(code);
        throw new WhatsAppException("WhatsApp refused the message (HTTP "+status+(code.isEmpty()?"":", code "+code)+")",!retry);
    }
}
