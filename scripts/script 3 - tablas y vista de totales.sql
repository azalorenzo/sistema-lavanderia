-- TABLAS
SET search_path TO lavanderia;

-- CLIENTE
CREATE TABLE cliente (
    id_cliente SERIAL PRIMARY KEY,
    nombre     VARCHAR(30)  NOT NULL,
    apellidos  VARCHAR(40)  NOT NULL,
    telefono   VARCHAR(15),
    correo     VARCHAR(60)  UNIQUE
);

-- EMPLEADO
CREATE TABLE empleado (
    id_empleado SERIAL PRIMARY KEY,
    nombre      VARCHAR(30)  NOT NULL,
    apellidos   VARCHAR(40)  NOT NULL,
    telefono    VARCHAR(15)
);

-- ROL
CREATE TABLE rol (
    id_rol      SERIAL PRIMARY KEY,
    nombre      VARCHAR(25)  NOT NULL UNIQUE,
    descripcion VARCHAR(120)
);

-- USUARIO
CREATE TABLE usuario (
    id_usuario      SERIAL PRIMARY KEY,
    nombre_usuario  VARCHAR(25)  NOT NULL UNIQUE,
    contrasena_hash VARCHAR(255) NOT NULL,
    id_empleado     INT          NOT NULL UNIQUE,
    id_rol          INT          NOT NULL,
    CONSTRAINT fk_usuario_empleado
        FOREIGN KEY (id_empleado) REFERENCES empleado (id_empleado)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    CONSTRAINT fk_usuario_rol
        FOREIGN KEY (id_rol) REFERENCES rol (id_rol)
        ON UPDATE CASCADE ON DELETE RESTRICT
);

-- MAQUINA
CREATE TABLE maquina (
    id_maquina       SERIAL PRIMARY KEY,
    capacidad_kg     NUMERIC(5,2)  NOT NULL CHECK (capacidad_kg > 0),
    tarifa_ciclo     NUMERIC(10,2) NOT NULL CHECK (tarifa_ciclo >= 0),
    estado_operativo VARCHAR(20)   NOT NULL DEFAULT 'Disponible'
        CHECK (estado_operativo IN ('Disponible', 'En uso', 'Mantenimiento', 'Fuera de servicio'))
);

-- MAQUINA_PROGRAMA
CREATE TABLE maquina_programa (
    id_maquina INT         NOT NULL,
    programa   VARCHAR(30) NOT NULL,
    PRIMARY KEY (id_maquina, programa),
    CONSTRAINT fk_maquina_programa_maquina
        FOREIGN KEY (id_maquina) REFERENCES maquina (id_maquina)
        ON UPDATE CASCADE ON DELETE CASCADE
);

-- PRODUCTO
CREATE TABLE producto (
    id_producto   SERIAL PRIMARY KEY,
    tipo_producto VARCHAR(40)   NOT NULL UNIQUE,
    unidad_cobro  VARCHAR(15)   NOT NULL
        CHECK (unidad_cobro IN ('kg', 'pieza', 'par', 'juego', 'carga')),
    precio_base   NUMERIC(10,2) NOT NULL CHECK (precio_base >= 0)
);

-- SERVICIO
CREATE TABLE servicio (
    id_servicio   SERIAL PRIMARY KEY,
    tipo          VARCHAR(20)  NOT NULL
        CHECK (tipo IN ('Autoservicio', 'Por encargo')),
    estado        VARCHAR(20)  NOT NULL DEFAULT 'Pendiente'
        CHECK (estado IN ('Pendiente', 'En proceso', 'Listo', 'Entregado', 'Cancelado')),
    fecha_entrega TIMESTAMPTZ,
    observaciones VARCHAR(250),
    id_cliente    INT,
    id_empleado   INT,
    CONSTRAINT fk_servicio_cliente
        FOREIGN KEY (id_cliente) REFERENCES cliente (id_cliente)
        ON UPDATE CASCADE ON DELETE SET NULL,
    CONSTRAINT fk_servicio_empleado
        FOREIGN KEY (id_empleado) REFERENCES empleado (id_empleado)
        ON UPDATE CASCADE ON DELETE SET NULL
);

-- PAGO
CREATE TABLE pago (
    id_pago     SERIAL PRIMARY KEY,
    fecha_pago  TIMESTAMPTZ   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    metodo_pago VARCHAR(20)   NOT NULL
        CHECK (metodo_pago IN ('Efectivo', 'Tarjeta', 'Transferencia')),
    monto       NUMERIC(10,2) NOT NULL CHECK (monto > 0),
    id_servicio INT           NOT NULL,
    id_cliente  INT,
    CONSTRAINT fk_pago_servicio
        FOREIGN KEY (id_servicio) REFERENCES servicio (id_servicio)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    CONSTRAINT fk_pago_cliente
        FOREIGN KEY (id_cliente) REFERENCES cliente (id_cliente)
        ON UPDATE CASCADE ON DELETE SET NULL
);

-- SERVICIO_MAQUINA
CREATE TABLE servicio_maquina (
    id_servicio     INT           NOT NULL,
    id_maquina      INT           NOT NULL,
    inicio          TIMESTAMPTZ   NOT NULL,
    fin             TIMESTAMPTZ,
    tarifa_aplicada NUMERIC(10,2) NOT NULL CHECK (tarifa_aplicada >= 0),
    PRIMARY KEY (id_servicio, id_maquina, inicio),
    CONSTRAINT chk_servicio_maquina_fechas
        CHECK (fin IS NULL OR fin >= inicio),
    CONSTRAINT fk_servicio_maquina_servicio
        FOREIGN KEY (id_servicio) REFERENCES servicio (id_servicio)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT fk_servicio_maquina_maquina
        FOREIGN KEY (id_maquina) REFERENCES maquina (id_maquina)
        ON UPDATE CASCADE ON DELETE RESTRICT
);

-- SERVICIO_PRODUCTO
CREATE TABLE servicio_producto (
    id_servicio     INT           NOT NULL,
    id_producto     INT           NOT NULL,
    cantidad        NUMERIC(8,2)  NOT NULL CHECK (cantidad > 0),
    precio_aplicado NUMERIC(10,2) NOT NULL CHECK (precio_aplicado >= 0),
    PRIMARY KEY (id_servicio, id_producto),
    CONSTRAINT fk_servicio_producto_servicio
        FOREIGN KEY (id_servicio) REFERENCES servicio (id_servicio)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT fk_servicio_producto_producto
        FOREIGN KEY (id_producto) REFERENCES producto (id_producto)
        ON UPDATE CASCADE ON DELETE RESTRICT
);


-- VISTA PARA EL ATRIBUTO DERIVADO 'total_servicio'
CREATE VIEW v_servicio_total AS
SELECT s.id_servicio, s.tipo,s.estado, s.fecha_entrega, s.observaciones, s.id_cliente, s.id_empleado,
    CASE
        WHEN s.tipo = 'Autoservicio' THEN COALESCE((
            SELECT SUM(sm.tarifa_aplicada) FROM servicio_maquina sm WHERE sm.id_servicio = s.id_servicio), 0.00)
        ELSE COALESCE((
            SELECT SUM(sp.cantidad * sp.precio_aplicado) FROM servicio_producto sp WHERE sp.id_servicio = s.id_servicio), 0.00)
    END AS total_servicio
FROM servicio s;