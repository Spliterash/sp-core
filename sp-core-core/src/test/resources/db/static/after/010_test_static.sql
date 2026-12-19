-- Static object the model cannot express: a partial unique index.
CREATE UNIQUE INDEX gadget_name_active_idx ON gadget (name) WHERE price > 0;
