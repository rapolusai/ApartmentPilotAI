-- WhatsApp alerts to the matching technician when an issue is raised. Additive only: no existing record is changed.
-- Apartment switch (Admin turns it on). Off by default so nothing is sent until an Admin chooses to.
ALTER TABLE ap_settings ADD COLUMN tech_alerts boolean NOT NULL DEFAULT false;
-- Per-vendor switch, so one technician can be left out without changing the apartment setting.
ALTER TABLE ap_contact ADD COLUMN whatsapp_alerts boolean NOT NULL DEFAULT true;
-- Outbox and history of alerts. The background sender reads PENDING rows; raising an issue never waits on WhatsApp.
CREATE TABLE ap_tech_alert (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL REFERENCES ap_tenant(id),
 ticket_id uuid NOT NULL,
 contact_id uuid NOT NULL,
 phone varchar(20) NOT NULL,
 status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','SENT','FAILED')),
 attempts int NOT NULL DEFAULT 0,
 error varchar(200),
 requested_by uuid,
 created_at timestamptz NOT NULL DEFAULT now(),
 sent_at timestamptz,
 FOREIGN KEY(tenant_id,ticket_id) REFERENCES ap_ticket(tenant_id,id),
 FOREIGN KEY(tenant_id,contact_id) REFERENCES ap_contact(tenant_id,id)
);
CREATE INDEX ap_tech_alert_pending ON ap_tech_alert(created_at) WHERE status='PENDING';
CREATE INDEX ap_tech_alert_ticket ON ap_tech_alert(tenant_id,ticket_id);
