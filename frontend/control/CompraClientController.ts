/**
 * =====================================================================
 * CompraClientController — Capa CONTROL (cliente) del módulo Compras.
 * ---------------------------------------------------------------------
 * Sprint 1: HU-05 Generar Compra · HU-09 Consultar Compras.
 * Sprint 2:
 *   • Consulta de compras y facturas para Estudiante y Administrador
 *     (con filtro opcional por estado).
 *   • Procesar Pago Simulado con comprobante completo (Pago Móvil / Transferencia).
 *   • Biblioteca Virtual: listado y descarga de guías PDF desbloqueadas.
 * =====================================================================
 */
import { ApiClient, type RespuestaApi } from './ApiClient'
import { carritoController } from './CarritoClientController'

export type EstadoCompra = 'PENDIENTE_PAGO' | 'PAGADA' | 'CANCELADA'
export type MetodoPago = 'PAGO_MOVIL' | 'TRANSFERENCIA'

export interface DetalleCompra {
  productoId: number | null
  codigo: string
  nombre: string
  cantidad: number
  precioUnitario: number
  subtotal: number
}

/** Resumen previo a la orden (HU-05, paso 1). */
export interface ResumenCompra {
  carritoVacio: boolean
  mensaje: string
  detalles: DetalleCompra[]
  total: number
  moneda: 'Bs.'
}

/** Orden registrada / historial (Estudiante y Administrador). */
export interface Compra {
  id: number
  numeroOrden: string
  fecha: string
  estado: EstadoCompra
  estadoEtiqueta: string
  cliente: string
  correoCliente: string
  total: number
  moneda: 'Bs.'
  metodoPago: MetodoPago | null
  metodoPagoEtiqueta: string | null
  bancoOrigen: string | null
  documentoPago: string | null
  referenciaPago: string | null
  fechaPago: string | null
  detalles: DetalleCompra[]
}

/** Factura completa de una orden (comprador + comprobante de pago + detalle + total). */
export interface Factura {
  id: number
  numeroOrden: string
  fecha: string
  estado: EstadoCompra
  estadoEtiqueta: string
  cliente: string
  correo: string
  telefono: string | null
  metodoPago: MetodoPago | null
  metodoPagoEtiqueta: string | null
  bancoOrigen: string | null
  documentoPago: string | null
  referenciaPago: string | null
  fechaPago: string | null
  detalles: DetalleCompra[]
  unidades: number
  total: number
  moneda: 'Bs.'
}

/** Datos del formulario "Procesar pago" (Sprint 2). */
export interface ProcesarPagoDatos {
  metodoPago: MetodoPago
  bancoOrigen: string
  documentoPago: string
  referenciaPago: string
}

/** Material digital desbloqueado en la Biblioteca Virtual del estudiante (Sprint 2). */
export interface RecursoBiblioteca {
  compraId: number
  detalleId: number
  numeroOrden: string
  fechaPago: string
  productoId: number | null
  codigoProducto: string
  nombreProducto: string
  nombreArchivo: string
}

class CompraClientController extends ApiClient {
  /** Bancos venezolanos frecuentes para el formulario de pago simulado. */
  readonly bancos = [
    'Banesco',
    'Banco de Venezuela',
    'Banco Mercantil',
    'BBVA Provincial',
    'Bancamiga',
    'Banco Nacional de Crédito (BNC)',
    'Banco del Tesoro',
    'Otro',
  ] as const

  constructor() {
    super('/api/compras')
  }

  /** GET /resumen — si carritoVacio es true la vista debe detener el flujo. */
  resumen(): Promise<ResumenCompra> {
    return this.get<ResumenCompra>('/resumen')
  }

  /** POST /api/compras — registra la orden "Pendiente de Pago". */
  async generar(): Promise<RespuestaApi<Compra>> {
    const r = await this.post<RespuestaApi<Compra>>()
    carritoController.limpiar()
    return r
  }

  /**
   * GET /api/compras[?estado=...] — historial de órdenes.
   * Estudiante = propias; Administrador = todas las del sistema.
   */
  historial(estado = ''): Promise<Compra[]> {
    const qs = estado.trim() ? `?${new URLSearchParams({ estado: estado.trim() })}` : ''
    return this.get<Compra[]>(qs)
  }

  /** GET /api/compras/{id}/factura — factura de una orden (propia en estudiante, cualquiera en admin). */
  factura(id: number): Promise<Factura> {
    return this.get<Factura>(`/${id}/factura`)
  }

  /** Formulario inicial para procesar pago simulado. */
  pagoVacio(): ProcesarPagoDatos {
    return {
      metodoPago: 'PAGO_MOVIL',
      bancoOrigen: 'Banesco',
      documentoPago: '',
      referenciaPago: '',
    }
  }

  /** Validación previa en cliente de los datos del comprobante de pago (Sprint 2). */
  validarPago(datos: ProcesarPagoDatos): Record<string, string> {
    const e: Record<string, string> = {}
    if (datos.metodoPago !== 'PAGO_MOVIL' && datos.metodoPago !== 'TRANSFERENCIA') {
      e.metodoPago = 'Seleccione un método de pago válido'
    }
    const banco = datos.bancoOrigen.trim()
    if (!banco || banco.length > 80) {
      e.bancoOrigen = 'Seleccione o indique el banco de origen'
    }
    const doc = datos.documentoPago.trim()
    if (doc.length < 6 || doc.length > 30) {
      e.documentoPago = 'Ingrese la cédula o teléfono del pagador (6 a 30 caracteres)'
    }
    if (!/^[0-9]{6,12}$/.test(datos.referenciaPago.trim())) {
      e.referenciaPago = 'La referencia debe contener entre 6 y 12 dígitos numéricos'
    }
    return e
  }

  /** POST /api/compras/{id}/pago-simulado — procesa el pago simulado con comprobante. */
  registrarPagoSimulado(id: number, datos: ProcesarPagoDatos): Promise<RespuestaApi<Factura>> {
    return this.post<RespuestaApi<Factura>>(`/${id}/pago-simulado`, {
      metodoPago: datos.metodoPago,
      bancoOrigen: datos.bancoOrigen.trim(),
      documentoPago: datos.documentoPago.trim(),
      referenciaPago: datos.referenciaPago.trim(),
    })
  }

  /** GET /api/compras/biblioteca — lista las guías digitales desbloqueadas del estudiante. */
  listarBiblioteca(): Promise<RecursoBiblioteca[]> {
    return this.get<RecursoBiblioteca[]>('/biblioteca')
  }

  /**
   * GET /api/compras/biblioteca/{compraId}/items/{detalleId}/descargar
   * Descarga el PDF 1.4 generado por el backend y lo guarda en el dispositivo del usuario.
   */
  async descargarRecurso(compraId: number, detalleId: number, nombreFallback: string): Promise<void> {
    const { blob, nombreArchivo } = await this.descargarBlob(`/biblioteca/${compraId}/items/${detalleId}/descargar`)
    const url = URL.createObjectURL(blob)
    const enlace = document.createElement('a')
    enlace.href = url
    enlace.download = nombreArchivo || nombreFallback || `CampusMarket-Guia-${detalleId}.pdf`
    document.body.appendChild(enlace)
    enlace.click()
    document.body.removeChild(enlace)
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
}

export const compraController = new CompraClientController()
