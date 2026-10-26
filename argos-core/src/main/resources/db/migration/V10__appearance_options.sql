-- Named themes beyond light and dark, and the options of the appearance settings.
ALTER TABLE console_accounts DROP CONSTRAINT console_accounts_theme_check;
ALTER TABLE console_accounts ADD CONSTRAINT console_accounts_theme_check CHECK (theme IN ('system', 'light', 'dark',
    'lighter', 'solarized', 'oceanic', 'palenight', 'deep-ocean', 'darker'));
ALTER TABLE console_accounts ADD COLUMN high_contrast BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE console_accounts ADD COLUMN compact BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE console_accounts ADD COLUMN reduce_motion BOOLEAN NOT NULL DEFAULT false;
