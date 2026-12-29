-- Segundo factor de los administradores (BE-25): secreto TOTP cifrado y último paso aceptado (no se reutiliza un código).
ALTER TABLE cuenta
    ADD COLUMN totp_secreto     text,
    ADD COLUMN totp_ultimo_paso bigint NOT NULL DEFAULT -1,
    ADD CONSTRAINT cuenta_admin_con_totp CHECK (tipo <> 'ADMINISTRADOR' OR totp_secreto IS NOT NULL),
    ADD CONSTRAINT cuenta_negocio_sin_totp CHECK (tipo <> 'NEGOCIO' OR totp_secreto IS NULL);

-- Hasta cuándo la sesión confirmó la identidad de nuevo (acciones sensibles del administrador).
ALTER TABLE sesion ADD COLUMN reautenticada_hasta timestamptz;
