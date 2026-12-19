-- Constraints the entity model cannot express; the names are in @DbConstraint, which is how a violation is reported against the fields.
ALTER TABLE product_category ADD CONSTRAINT ck_product_category_position CHECK ("position" <= 1000);
ALTER TABLE catalog_product ADD CONSTRAINT ex_catalog_product_pack_price EXCLUDE USING gist (pack_id WITH =, price WITH =) WHERE (pack_id IS NOT NULL);
