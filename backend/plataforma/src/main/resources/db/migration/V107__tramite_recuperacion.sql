ALTER TABLE tramite_soporte DROP CONSTRAINT tramite_soporte_tipo_check;
ALTER TABLE tramite_soporte ADD CONSTRAINT tramite_soporte_tipo_check CHECK (tipo IN ('CORRECCION_DATOS', 'REEMPLAZO_DUENO', 'RECUPERACION_ACCESO'));
