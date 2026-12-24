package com.rapolus.apartmentpilotai.whatsapp;
import java.util.List;
/** Sends one approved WhatsApp template message. Replaced by a fake in tests. */
public interface WhatsAppGateway {
    /** True when the server has a WhatsApp Business number, token and template configured and the switch is on. */
    boolean ready();
    /**
     * Sends the issue-alert template to one phone number (digits with country code, no plus).
     * Throws {@link WhatsAppException} with a short, non-secret reason when Meta refuses or cannot be reached.
     */
    void sendTemplate(String to,List<String> bodyParams);
    final class WhatsAppException extends RuntimeException {
        private final boolean permanent;
        public WhatsAppException(String reason,boolean permanent) {
            super(reason);
            this.permanent=permanent;
        }
        /** A permanent failure (bad number, template rejected) is not retried. */
        public boolean permanent() {
            return permanent;
        }
    }
}
