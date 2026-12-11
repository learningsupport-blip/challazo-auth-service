-- Default products, the same as challazo-backend seeds on startup.
INSERT INTO products (name, category, associate_all_niat_campuses) VALUES
    ('NIAT',              'NIAT',     true),
    ('NxtWave Academy',   'NON_NIAT', false),
    ('NxtWave Launchpad', 'NON_NIAT', false),
    ('General',           'GENERAL',  false);
