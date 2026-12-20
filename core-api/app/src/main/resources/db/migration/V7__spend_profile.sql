-- F12: a spending questionnaire, for users who have not recorded enough spends. Monthly rupees per category.
-- Optional: without a row, the profile is built from recorded spends.
CREATE TABLE spend_profile (
    user_id          bigint        PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    dining           numeric(12,2) NOT NULL DEFAULT 0 CHECK (dining >= 0),
    groceries        numeric(12,2) NOT NULL DEFAULT 0 CHECK (groceries >= 0),
    online_shopping  numeric(12,2) NOT NULL DEFAULT 0 CHECK (online_shopping >= 0),
    travel           numeric(12,2) NOT NULL DEFAULT 0 CHECK (travel >= 0),
    fuel             numeric(12,2) NOT NULL DEFAULT 0 CHECK (fuel >= 0),
    other            numeric(12,2) NOT NULL DEFAULT 0 CHECK (other >= 0),
    updated_at       timestamptz   NOT NULL DEFAULT now()
);
