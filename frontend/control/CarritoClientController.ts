/**
 * =====================================================================
 * CarritoClientController — Capa CONTROL (cliente) del módulo Carrito.
 * ---------------------------------------------------------------------
 * Sprint 1: HU-04 Agregar a Carrito · HU-08 Consultar Carrito.
 * Sprint 2: Modificar cantidad de un ítem y Eliminar un ítem específico.
 *
 * Responsabilidad única (SRP): operaciones del carrito y el estado reactivo
 * que alimenta el ícono/badge del encabezado.
 *
 * Tres modos, según quién usa la página:
 *   • 'invitado'      → visitante sin sesión: los ítems se guardan en el
 *                       navegador (localStorage); stock y precios se piden al servidor.
 *   • 'estudiante'    → con sesión: el carrito se guarda en la base de datos.
 *   • 'deshabilitado' → administrador: no tiene carrito.
 *
 * Patrón Strategy + SOLID:
 *   • OCP/DIP: el controlador trabaja contra la interfaz AlmacenCarrito y no
 *     sabe DÓNDE se guardan los ítems. Cambiar de modo = cambiar de estrategia.
 *   • LSP: AlmacenInvitado y AlmacenServidor son intercambiables.
 * =====================================================================
 */
import { reactive } from 'vue'
import { ApiClient, ApiError, type RespuestaApi } from './ApiClient'

export interface ItemCarrito {
  productoId: number
  codigo: string
  nombre: string
  imagenUrl: string
  precioUnitario: number
  cantidad: number
  subtotal: number
  stockActual: number
}

export interface Carrito {
  items: ItemCarrito[]
  cantidadTotal: number
  total: number
  moneda: 'Bs.'
  vacio: boolean
}

/** Resultado de la verificación de inventario (paso previo a confirmar). */
export interface Disponibilidad {
  productoId: number
  nombre: string
  cantidadSolicitada: number
  cantidadEnCarrito: number
  stockActual: number
  disponible: boolean
  subtotalBs: number
  mensaje: string
}

export type ModoCarrito = 'invitado' | 'estudiante' | 'deshabilitado'

/** Ítem mínimo que se guarda en el navegador: solo id y cantidad (nunca precios). */
interface ItemLocal {
  productoId: number
  cantidad: number
}

/** Funciones HTTP que el controlador presta a las estrategias (inyección de dependencias). */
interface Http {
  get<T>(ruta: string): Promise<T>
  post<T>(ruta: string, cuerpo?: unknown): Promise<T>
  put<T>(ruta: string, cuerpo?: unknown): Promise<T>
  eliminar<T>(ruta: string): Promise<T>
}

/** Contrato común de los almacenes de carrito (abstracción de la que depende el controlador). */
interface AlmacenCarrito {
  consultar(): Promise<Carrito>
  verificar(productoId: number, cantidad: number): Promise<Disponibilidad>
  agregar(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>>
  actualizarCantidad(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>>
  eliminarItem(productoId: number): Promise<RespuestaApi<Carrito>>
  vaciar(): Promise<void>
}

const CARRITO_VACIO: Carrito = { items: [], cantidadTotal: 0, total: 0, moneda: 'Bs.', vacio: true }

// ---------------------------------------------------------------------
// Estrategia 1: carrito guardado en la base de datos (estudiante)
// ---------------------------------------------------------------------
class AlmacenServidor implements AlmacenCarrito {
  constructor(private readonly http: Http) {}

  /** GET /api/carrito */
  consultar(): Promise<Carrito> {
    return this.http.get<Carrito>('')
  }

  /** GET /api/carrito/disponibilidad */
  verificar(productoId: number, cantidad: number): Promise<Disponibilidad> {
    const qs = new URLSearchParams({ productoId: String(productoId), cantidad: String(cantidad) })
    return this.http.get<Disponibilidad>(`/disponibilidad?${qs}`)
  }

  /** POST /api/carrito/items */
  agregar(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>> {
    return this.http.post<RespuestaApi<Carrito>>('/items', { productoId, cantidad })
  }

  /** PUT /api/carrito/items/{productoId} — Sprint 2 */
  actualizarCantidad(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>> {
    return this.http.put<RespuestaApi<Carrito>>(`/items/${productoId}`, { cantidad })
  }

  /** DELETE /api/carrito/items/{productoId} — Sprint 2 */
  eliminarItem(productoId: number): Promise<RespuestaApi<Carrito>> {
    return this.http.eliminar<RespuestaApi<Carrito>>(`/items/${productoId}`)
  }

  /** DELETE /api/carrito */
  async vaciar(): Promise<void> {
    await this.http.eliminar('')
  }
}

// ---------------------------------------------------------------------
// Estrategia 2: carrito en el navegador (visitante sin sesión)
// ---------------------------------------------------------------------
class AlmacenInvitado implements AlmacenCarrito {
  /** Clave de localStorage donde vive el carrito del visitante. */
  static readonly CLAVE = 'campusmarket.carritoInvitado'

  constructor(private readonly http: Http) {}

  /** Lee los ítems del navegador. Si el almacenamiento falla o está corrupto, devuelve lista vacía. */
  leer(): ItemLocal[] {
    try {
      const datos = JSON.parse(localStorage.getItem(AlmacenInvitado.CLAVE) ?? '[]')
      return Array.isArray(datos)
        ? datos.filter((i): i is ItemLocal => Number.isInteger(i?.productoId) && Number.isInteger(i?.cantidad) && i.cantidad > 0)
        : []
    } catch {
      return []
    }
  }

  /** Guarda los ítems en el navegador. */
  escribir(items: ItemLocal[]): void {
    try {
      localStorage.setItem(AlmacenInvitado.CLAVE, JSON.stringify(items))
    } catch {
      /* Navegación privada o almacenamiento bloqueado: se ignora sin romper la página. */
    }
  }

  /** Borra el carrito del navegador. */
  async vaciar(): Promise<void> {
    this.escribir([])
  }

  /** POST /api/carrito/cotizacion: el servidor calcula precios y totales reales. */
  async consultar(): Promise<Carrito> {
    const items = this.leer()
    if (items.length === 0) return { ...CARRITO_VACIO }
    const carrito = await this.http.post<Carrito>('/cotizacion', { items })
    const existentes = new Set(carrito.items.map(i => i.productoId))
    this.escribir(items.filter(i => existentes.has(i.productoId)))
    return carrito
  }

  /** GET /api/carrito/disponibilidad enviando cuántas unidades ya hay en el navegador. */
  verificar(productoId: number, cantidad: number): Promise<Disponibilidad> {
    const enCarrito = this.leer().find(i => i.productoId === productoId)?.cantidad ?? 0
    const qs = new URLSearchParams({ productoId: String(productoId), cantidad: String(cantidad), enCarrito: String(enCarrito) })
    return this.http.get<Disponibilidad>(`/disponibilidad?${qs}`)
  }

  /** Re-verifica stock y guarda en el navegador. */
  async agregar(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>> {
    const d = await this.verificar(productoId, cantidad)
    if (!d.disponible) throw new ApiError(409, d.mensaje, {}, { stockActual: d.stockActual })
    const items = this.leer()
    const existente = items.find(i => i.productoId === productoId)
    if (existente) existente.cantidad += cantidad
    else items.push({ productoId, cantidad })
    this.escribir(items)
    return { mensaje: 'Producto agregado al carrito exitosamente', datos: await this.consultar() }
  }

  /**
   * Sprint 2 — Actualiza la cantidad total de un producto en el carrito de invitado.
   * Valida contra /disponibilidad pasando enCarrito=0 (porque cantidad ya es el nuevo total).
   */
  async actualizarCantidad(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>> {
    const items = this.leer()
    const existente = items.find(i => i.productoId === productoId)
    if (!existente) throw new ApiError(404, 'El producto no se encuentra en tu carrito.')

    const qs = new URLSearchParams({ productoId: String(productoId), cantidad: String(cantidad), enCarrito: '0' })
    const d = await this.http.get<Disponibilidad>(`/disponibilidad?${qs}`)
    if (!d.disponible) throw new ApiError(409, d.mensaje, {}, { stockActual: d.stockActual })

    existente.cantidad = cantidad
    this.escribir(items)
    return { mensaje: 'Cantidad actualizada en tu carrito.', datos: await this.consultar() }
  }

  /** Sprint 2 — Elimina un ítem individual del carrito de invitado y recotiza. */
  async eliminarItem(productoId: number): Promise<RespuestaApi<Carrito>> {
    const items = this.leer()
    const restantes = items.filter(i => i.productoId !== productoId)
    if (restantes.length === items.length) {
      throw new ApiError(404, 'El producto no se encuentra en tu carrito.')
    }
    this.escribir(restantes)
    return { mensaje: 'Producto eliminado de tu carrito.', datos: await this.consultar() }
  }
}

// ---------------------------------------------------------------------
// Controlador público
// ---------------------------------------------------------------------
class CarritoClientController extends ApiClient {
  /** Estado compartido: el encabezado muestra cantidadTotal y la vista del carrito los ítems. */
  readonly estado = reactive<Carrito & { modo: ModoCarrito }>({ ...CARRITO_VACIO, modo: 'invitado' })

  private readonly invitado: AlmacenInvitado
  private readonly servidor: AlmacenServidor
  private almacen: AlmacenCarrito

  constructor() {
    super('/api/carrito')
    const http: Http = {
      get: r => this.get(r),
      post: (r, c) => this.post(r, c),
      put: (r, c) => this.put(r, c),
      eliminar: r => this.delete(r),
    }
    this.invitado = new AlmacenInvitado(http)
    this.servidor = new AlmacenServidor(http)
    this.almacen = this.invitado
  }

  /** @returns true si el carrito está disponible (visitante o estudiante). */
  get habilitado(): boolean {
    return this.estado.modo !== 'deshabilitado'
  }

  /** @returns true si es el carrito del navegador (visitante). */
  get esInvitado(): boolean {
    return this.estado.modo === 'invitado'
  }

  /** Cambia de estrategia según el rol y refresca el ícono. */
  async usarModo(modo: ModoCarrito): Promise<void> {
    this.estado.modo = modo
    if (modo === 'deshabilitado') {
      this.actualizarEstado(CARRITO_VACIO)
      return
    }
    this.almacen = modo === 'estudiante' ? this.servidor : this.invitado
    await this.consultar().catch(() => this.actualizarEstado(CARRITO_VACIO))
  }

  /** HU-08: consulta el carrito del modo actual y actualiza el estado. */
  async consultar(): Promise<Carrito> {
    if (!this.habilitado) return { ...CARRITO_VACIO }
    const c = await this.almacen.consultar()
    this.actualizarEstado(c)
    return c
  }

  /** HU-04 paso 2: verifica el inventario. No modifica nada. */
  verificarDisponibilidad(productoId: number, cantidad: number): Promise<Disponibilidad> {
    return this.almacen.verificar(productoId, cantidad)
  }

  /** HU-04 paso 3: agrega y actualiza el ícono. */
  async agregar(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>> {
    const r = await this.almacen.agregar(productoId, cantidad)
    this.actualizarEstado(r.datos)
    return r
  }

  /** Sprint 2 — Modifica la cantidad de un ítem del carrito actual. */
  async actualizarCantidad(productoId: number, cantidad: number): Promise<RespuestaApi<Carrito>> {
    const r = await this.almacen.actualizarCantidad(productoId, cantidad)
    this.actualizarEstado(r.datos)
    return r
  }

  /** Sprint 2 — Elimina un ítem específico del carrito actual. */
  async eliminarItem(productoId: number): Promise<RespuestaApi<Carrito>> {
    const r = await this.almacen.eliminarItem(productoId)
    this.actualizarEstado(r.datos)
    return r
  }

  /** Al iniciar sesión como estudiante: une el carrito del navegador con el de la cuenta. */
  async fusionarCarritoInvitado(): Promise<string | null> {
    const items = this.invitado.leer()
    if (items.length === 0) return null
    const r = await this.post<RespuestaApi<Carrito>>('/fusion', { items })
    await this.invitado.vaciar()
    this.actualizarEstado(r.datos)
    return r.mensaje
  }

  /** Vacía el carrito del modo actual (navegador o BD) y pone el ícono en 0. */
  async vaciar(): Promise<void> {
    if (!this.habilitado) return
    await this.almacen.vaciar()
    this.actualizarEstado(CARRITO_VACIO)
  }

  /** Tras generar una orden, el backend vacía el carrito guardado: se refleja aquí. */
  limpiar(): void {
    this.actualizarEstado(CARRITO_VACIO)
  }

  private actualizarEstado(c: Carrito): void {
    Object.assign(this.estado, { items: c.items, cantidadTotal: c.cantidadTotal, total: c.total, moneda: c.moneda, vacio: c.vacio })
  }
}

export const carritoController = new CarritoClientController()
