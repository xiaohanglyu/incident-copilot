-- Feature 008: Cancel ends an OPEN or INVESTIGATING incident that was a false alarm, a
-- duplicate, or reported by mistake. CANCELLED is final, like CLOSED.

ALTER TABLE incident
    DROP CONSTRAINT incident_status_check,
    ADD CONSTRAINT incident_status_check
        CHECK (status IN ('OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED', 'CANCELLED'));

-- Existing events are only checked, never changed, so the append-only trigger stays quiet.
ALTER TABLE incident_event
    DROP CONSTRAINT incident_event_status_check,
    ADD CONSTRAINT incident_event_status_check CHECK (
        (previous_status IS NULL OR previous_status IN ('OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED', 'CANCELLED'))
        AND (new_status IS NULL OR new_status IN ('OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED', 'CANCELLED'))),
    -- A cancellation always says why.
    ADD CONSTRAINT incident_event_cancel_reason_check
        CHECK (new_status IS DISTINCT FROM 'CANCELLED' OR reason IS NOT NULL);
