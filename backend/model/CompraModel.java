package model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import model.ProductoModel.Producto;
import model.UsuarioModel.Usuario;

/**
 * =====================================================================
 * CompraModel — Capa MODEL del módulo Compras (Órdenes, Pagos y Biblioteca).
 * ---------------------------------------------------------------------
 * Sprint 1: HU-05 Generar Compra · HU-09 Consultar Compras.
 * Sprint 2:
 *   • Snapshot histórico (código + nombre) en compra_detalle y producto_id
 *     nullable (ON DELETE SET NULL): borrar un producto jamás rompe facturas.
 *   • Consultar compras y facturas tanto para ESTUDIANTE como ADMINISTRADOR.
 *   • Procesar pago simulado completo (método, banco, documento, referencia).
 *   • Biblioteca Virtual: recursos PDF desbloqueados en compras PAGADAS.
 *
 * SOLID: DIP vía {@link CompraRepository}; OCP — estados y métodos de pago
 * modelados con enums tipados.
 * =====================================================================
 */
public final class CompraModel {

    private CompraModel() { }

    /** Ciclo de vida de una orden. */
    public enum EstadoCompra {
        PENDIENTE_PAGO("Pendiente de Pago"), PAGADA("Pagada"), CANCELADA("Cancelada");

        private final String etiqueta;
        EstadoCompra(String etiqueta) { this.etiqueta = etiqueta; }
        /** Texto legible para la interfaz. */
        public String etiqueta() { return etiqueta; }
    }

    /** Métodos admitidos para el registro de pago simulado (Sprint 2). */
    public enum MetodoPago {
        PAGO_MOVIL("Pago Móvil"), TRANSFERENCIA("Transferencia Bancaria");

        private final String etiqueta;
        MetodoPago(String etiqueta) { this.etiqueta = etiqueta; }
        public String etiqueta() { return etiqueta; }
    }

    // -----------------------------------------------------------------
    // ENTIDADES JPA → tablas "compra" y "compra_detalle"
    // -----------------------------------------------------------------

    @Entity(name = "Compra")
    @Table(name = "compra")
    public static class Compra {

        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(name = "numero_orden", unique = true, length = 30)
        private String numeroOrden;

        /** Nullable (ON DELETE SET NULL): si el usuario se borra, la orden y sus ingresos sobreviven. */
        @ManyToOne(fetch = FetchType.LAZY, optional = true)
        @JoinColumn(name = "usuario_id")
        private Usuario usuario;

        @Column(name = "cliente_nombre", nullable = false, length = 100)
        private String clienteNombre = "";

        @Column(name = "cliente_correo", nullable = false, length = 120)
        private String clienteCorreo = "";

        @Column(nullable = false)
        private LocalDateTime fecha = LocalDateTime.now();

        @Enumerated(EnumType.STRING)
        @Column(nullable = false, length = 20)
        private EstadoCompra estado = EstadoCompra.PENDIENTE_PAGO;

        @Column(nullable = false, precision = 12, scale = 2)
        private BigDecimal total = BigDecimal.ZERO;

        @Enumerated(EnumType.STRING)
        @Column(name = "metodo_pago", length = 30)
        private MetodoPago metodoPago;

        @Column(name = "banco_origen", length = 80)
        private String bancoOrigen;

        @Column(name = "documento_pago", length = 30)
        private String documentoPago;

        @Column(name = "referencia_pago", length = 30)
        private String referenciaPago;

        @Column(name = "fecha_pago")
        private LocalDateTime fechaPago;

        @OneToMany(mappedBy = "compra", cascade = CascadeType.ALL, orphanRemoval = true)
        @OrderBy("id ASC")
        private List<CompraDetalle> detalles = new ArrayList<>();

        protected Compra() { }

        public Compra(Usuario usuario) {
            this.usuario = usuario;
            this.clienteNombre = usuario != null ? usuario.getNombre() : "";
            this.clienteCorreo = usuario != null ? usuario.getCorreo() : "";
        }

        /**
         * Añade un renglón copiando código, nombre y precio vigentes del producto
         * y recalcula el total de la orden.
         */
        public void agregarDetalle(Producto producto, int cantidad) {
            CompraDetalle d = new CompraDetalle(this, producto, cantidad, producto.getPrecio());
            detalles.add(d);
            total = total.add(d.getSubtotal());
        }

        /**
         * Asigna el número de orden legible "CM-AAAAMMDD-id".
         * Se llama después del INSERT porque necesita el id generado por la BD.
         */
        public void asignarNumeroOrden() {
            this.numeroOrden = "CM-" + fecha.format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + id;
        }

        /**
         * Sprint 2 — Registra el pago simulado con sus comprobantes y pasa la
         * orden de "Pendiente de Pago" a "Pagada".
         * @throws IllegalStateException si la orden ya no está pendiente de pago
         */
        public void registrarPagoSimulado(MetodoPago metodoPago, String bancoOrigen,
                                          String documentoPago, String referenciaPago) {
            if (estado != EstadoCompra.PENDIENTE_PAGO) {
                throw new IllegalStateException("La orden " + numeroOrden + " no está pendiente de pago.");
            }
            this.estado = EstadoCompra.PAGADA;
            this.metodoPago = metodoPago;
            this.bancoOrigen = bancoOrigen.trim();
            this.documentoPago = documentoPago.trim();
            this.referenciaPago = referenciaPago.trim();
            this.fechaPago = LocalDateTime.now();
        }

        public Long getId() { return id; }
        public String getNumeroOrden() { return numeroOrden; }
        public Usuario getUsuario() { return usuario; }
        public String getClienteNombre() { return clienteNombre; }
        public String getClienteCorreo() { return clienteCorreo; }
        public LocalDateTime getFecha() { return fecha; }
        public EstadoCompra getEstado() { return estado; }
        public BigDecimal getTotal() { return total; }
        public MetodoPago getMetodoPago() { return metodoPago; }
        public String getBancoOrigen() { return bancoOrigen; }
        public String getDocumentoPago() { return documentoPago; }
        public String getReferenciaPago() { return referenciaPago; }
        public LocalDateTime getFechaPago() { return fechaPago; }
        public List<CompraDetalle> getDetalles() { return detalles; }

        /** Nombre del comprador, seguro incluso si la cuenta del usuario fue eliminada. */
        public String nombreClienteEfectivo() {
            if (usuario != null) return usuario.getNombre();
            return (clienteNombre != null && !clienteNombre.isBlank()) ? clienteNombre : "Usuario eliminado";
        }

        /** Correo del comprador, seguro incluso si la cuenta del usuario fue eliminada. */
        public String correoClienteEfectivo() {
            if (usuario != null) return usuario.getCorreo();
            return (clienteCorreo != null && !clienteCorreo.isBlank()) ? clienteCorreo : "Cuenta eliminada";
        }

        /** Teléfono del comprador (null si no registró teléfono o si la cuenta fue eliminada). */
        public String telefonoClienteEfectivo() {
            return usuario != null ? usuario.getTelefono() : null;
        }
    }

    @Entity(name = "CompraDetalle")
    @Table(name = "compra_detalle")
    public static class CompraDetalle {

        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @ManyToOne(fetch = FetchType.LAZY, optional = false)
        @JoinColumn(name = "compra_id", nullable = false)
        private Compra compra;

        /** Nullable (ON DELETE SET NULL): si el producto se borra, el detalle sobrevive. */
        @ManyToOne(fetch = FetchType.LAZY, optional = true)
        @JoinColumn(name = "producto_id")
        private Producto producto;

        @Column(name = "producto_codigo", nullable = false, length = 30)
        private String productoCodigo = "";

        @Column(name = "producto_nombre", nullable = false, length = 120)
        private String productoNombre = "";

        @Column(nullable = false)
        private Integer cantidad;

        @Column(name = "precio_unitario", nullable = false, precision = 12, scale = 2)
        private BigDecimal precioUnitario;

        @Column(nullable = false, precision = 12, scale = 2)
        private BigDecimal subtotal;

        protected CompraDetalle() { }

        CompraDetalle(Compra compra, Producto producto, int cantidad, BigDecimal precioUnitario) {
            this.compra = compra;
            this.producto = producto;
            this.productoCodigo = producto.getCodigo();
            this.productoNombre = producto.getNombre();
            this.cantidad = cantidad;
            this.precioUnitario = precioUnitario;
            this.subtotal = precioUnitario.multiply(BigDecimal.valueOf(cantidad));
        }

        public Long getId() { return id; }
        public Producto getProducto() { return producto; }
        public String getProductoCodigo() { return productoCodigo; }
        public String getProductoNombre() { return productoNombre; }
        public Integer getCantidad() { return cantidad; }
        public BigDecimal getPrecioUnitario() { return precioUnitario; }
        public BigDecimal getSubtotal() { return subtotal; }

        /** Código efectivo del renglón, seguro incluso si el producto fue eliminado. */
        public String codigoEfectivo() {
            if (productoCodigo != null && !productoCodigo.isBlank()) return productoCodigo;
            return producto != null ? producto.getCodigo() : "SIN-CODIGO";
        }

        /** Nombre efectivo del renglón, seguro incluso si el producto fue eliminado. */
        public String nombreEfectivo() {
            if (productoNombre != null && !productoNombre.isBlank()) return productoNombre;
            return producto != null ? producto.getNombre() : "Producto eliminado";
        }
    }

    // -----------------------------------------------------------------
    // DTOs
    // -----------------------------------------------------------------

    /** Datos enviados por el estudiante al registrar el pago simulado (Sprint 2). */
    public record ProcesarPagoRequest(
            @NotNull(message = "Seleccione un método de pago")
            MetodoPago metodoPago,

            @NotBlank(message = "El banco de origen es obligatorio")
            @Size(max = 80, message = "El banco de origen admite máximo 80 caracteres")
            String bancoOrigen,

            @NotBlank(message = "El documento o teléfono del pagador es obligatorio")
            @Size(min = 6, max = 30, message = "El documento o teléfono debe tener entre 6 y 30 caracteres")
            String documentoPago,

            @NotBlank(message = "El número de referencia es obligatorio")
            @Pattern(regexp = "^[0-9]{6,12}$", message = "La referencia debe contener entre 6 y 12 dígitos numéricos")
            String referenciaPago
    ) { }

    /** Renglón del resumen, historial o factura (precios en Bs.; tolera producto eliminado). */
    public record DetalleResponse(Long productoId, String codigo, String nombre, int cantidad,
                                  BigDecimal precioUnitario, BigDecimal subtotal) {
        public static DetalleResponse desde(CompraDetalle d) {
            Long prodId = d.getProducto() != null ? d.getProducto().getId() : null;
            return new DetalleResponse(prodId, d.codigoEfectivo(), d.nombreEfectivo(),
                    d.getCantidad(), d.getPrecioUnitario(), d.getSubtotal());
        }
    }

    /**
     * "Resumen de Compra" previo a generar la orden (HU-05).
     * Si {@code carritoVacio} es true, el frontend muestra la alerta y detiene el flujo.
     */
    public record ResumenCompraResponse(boolean carritoVacio, String mensaje,
                                        List<DetalleResponse> detalles, BigDecimal total, String moneda) { }

    /** Orden registrada o consultada en el historial (estudiante y administrador). */
    public record CompraResponse(
            Long id, String numeroOrden, LocalDateTime fecha, String estado,
            String estadoEtiqueta, String cliente, String correoCliente,
            BigDecimal total, String moneda,
            String metodoPago, String metodoPagoEtiqueta,
            String bancoOrigen, String documentoPago, String referenciaPago, LocalDateTime fechaPago,
            List<DetalleResponse> detalles) {
        public static CompraResponse desde(Compra c) {
            MetodoPago mp = c.getMetodoPago();
            return new CompraResponse(
                    c.getId(), c.getNumeroOrden(), c.getFecha(), c.getEstado().name(),
                    c.getEstado().etiqueta(), c.nombreClienteEfectivo(), c.correoClienteEfectivo(),
                    c.getTotal(), "Bs.",
                    mp != null ? mp.name() : null, mp != null ? mp.etiqueta() : null,
                    c.getBancoOrigen(), c.getDocumentoPago(), c.getReferenciaPago(), c.getFechaPago(),
                    c.getDetalles().stream().map(DetalleResponse::desde).toList());
        }
    }

    /**
     * Factura de una orden: datos del comprador + comprobante de pago + detalle + total en Bs.
     * Visible para el dueño de la orden y para el administrador.
     */
    public record FacturaResponse(
            Long id, String numeroOrden, LocalDateTime fecha, String estado,
            String estadoEtiqueta, String cliente, String correo, String telefono,
            String metodoPago, String metodoPagoEtiqueta,
            String bancoOrigen, String documentoPago, String referenciaPago, LocalDateTime fechaPago,
            List<DetalleResponse> detalles, int unidades, BigDecimal total, String moneda) {
        public static FacturaResponse desde(Compra c) {
            List<DetalleResponse> detalles = c.getDetalles().stream().map(DetalleResponse::desde).toList();
            MetodoPago mp = c.getMetodoPago();
            return new FacturaResponse(
                    c.getId(), c.getNumeroOrden(), c.getFecha(), c.getEstado().name(),
                    c.getEstado().etiqueta(), c.nombreClienteEfectivo(), c.correoClienteEfectivo(),
                    c.telefonoClienteEfectivo(),
                    mp != null ? mp.name() : null, mp != null ? mp.etiqueta() : null,
                    c.getBancoOrigen(), c.getDocumentoPago(), c.getReferenciaPago(), c.getFechaPago(),
                    detalles, detalles.stream().mapToInt(DetalleResponse::cantidad).sum(),
                    c.getTotal(), "Bs.");
        }
    }

    /** Material digital desbloqueado en la Biblioteca Virtual tras pagar una compra (Sprint 2). */
    public record RecursoBibliotecaResponse(
            Long compraId, Long detalleId, String numeroOrden, LocalDateTime fechaPago,
            Long productoId, String codigoProducto, String nombreProducto, String nombreArchivo) { }

    // -----------------------------------------------------------------
    // EVENTOS DE DOMINIO
    // -----------------------------------------------------------------

    /** Se publica al registrar una orden. EmailNotificationController lo escucha tras el commit. */
    public record CompraRegistradaEvent(String correo, String nombre, String numeroOrden,
                                        BigDecimal total, List<DetalleResponse> detalles) { }

    /** Se publica al registrar el pago simulado completo de una orden. */
    public record CompraPagadaEvent(String correo, String nombre, String numeroOrden, BigDecimal total,
                                    String metodoPagoEtiqueta, String bancoOrigen, String referenciaPago) { }

    // -----------------------------------------------------------------
    // REPOSITORIO
    // -----------------------------------------------------------------

    public interface CompraRepository extends JpaRepository<Compra, Long> {

        /** Historial de la cuenta activa, de la más reciente a la más antigua (LEFT JOIN FETCH evita N+1). */
        @Query("""
               SELECT DISTINCT c FROM Compra c
               LEFT JOIN FETCH c.usuario
               LEFT JOIN FETCH c.detalles d
               LEFT JOIN FETCH d.producto
               WHERE c.usuario.id = :usuarioId
               ORDER BY c.fecha DESC
               """)
        List<Compra> historialDeUsuario(@Param("usuarioId") Long usuarioId);

        /**
         * Listado global para el ADMINISTRADOR, con filtro opcional por estado.
         * Usa LEFT JOIN FETCH c.usuario para incluir también compras de usuarios eliminados.
         */
        @Query("""
               SELECT DISTINCT c FROM Compra c
               LEFT JOIN FETCH c.usuario
               LEFT JOIN FETCH c.detalles d
               LEFT JOIN FETCH d.producto
               WHERE (:estado IS NULL OR c.estado = :estado)
               ORDER BY c.fecha DESC
               """)
        List<Compra> listarTodas(@Param("estado") EstadoCompra estado);

        /**
         * Una orden con su detalle y su comprador, SOLO si pertenece al estudiante
         * indicado. Así un estudiante no puede ver ni pagar la factura de otra persona.
         */
        @Query("""
               SELECT c FROM Compra c
               LEFT JOIN FETCH c.usuario
               LEFT JOIN FETCH c.detalles d
               LEFT JOIN FETCH d.producto
               WHERE c.id = :id AND c.usuario.id = :usuarioId
               """)
        Optional<Compra> buscarDeUsuario(@Param("id") Long id, @Param("usuarioId") Long usuarioId);

        /**
         * Consulta de cualquier factura por id (para uso del ADMINISTRADOR).
         * Usa LEFT JOIN FETCH c.usuario para soportar facturas de usuarios ya eliminados.
         */
        @Query("""
               SELECT c FROM Compra c
               LEFT JOIN FETCH c.usuario
               LEFT JOIN FETCH c.detalles d
               LEFT JOIN FETCH d.producto
               WHERE c.id = :id
               """)
        Optional<Compra> buscarConDetalle(@Param("id") Long id);

        /** Compras PAGADAS del estudiante para poblar su Biblioteca Virtual. */
        @Query("""
               SELECT DISTINCT c FROM Compra c
               LEFT JOIN FETCH c.usuario
               LEFT JOIN FETCH c.detalles d
               LEFT JOIN FETCH d.producto
               WHERE c.usuario.id = :usuarioId
                 AND c.estado = model.CompraModel.EstadoCompra.PAGADA
               ORDER BY c.fechaPago DESC, c.fecha DESC
               """)
        List<Compra> pagadasDeUsuario(@Param("usuarioId") Long usuarioId);

        /**
         * Sprint 2 — ¿El estudiante compró Y PAGÓ este producto?
         * Requisito para insertar una reseña (HU-10).
         */
        @Query("""
               SELECT COUNT(d) > 0 FROM CompraDetalle d
               WHERE d.compra.usuario.id = :usuarioId
                 AND d.producto.id = :productoId
                 AND d.compra.estado = model.CompraModel.EstadoCompra.PAGADA
               """)
        boolean usuarioComproProducto(@Param("usuarioId") Long usuarioId, @Param("productoId") Long productoId);
    }
}
