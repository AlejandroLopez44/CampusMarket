/**
 * =====================================================================
 * ResenaClientController — Capa CONTROL (cliente) del módulo Reseñas.
 * ---------------------------------------------------------------------
 * Sprint 1: HU-01 Consultar Reseña · HU-10 Insertar Reseña.
 * Sprint 2: Modificar Reseña propia (Estudiante) y Eliminar Reseña
 *           (Estudiante autor o Moderación de Administrador).
 * =====================================================================
 */
import { ApiClient, type RespuestaApi } from './ApiClient'

export interface Resena {
  id: number
  usuarioId: number
  autor: string
  fecha: string
  texto: string
  calificacion: number
}

/** Respuesta de "Consultar reseñas": si vacia=true, mostrar `mensaje`. */
export interface ListaResenas {
  productoId: number
  producto: string
  resenas: Resena[]
  vacia: boolean
  mensaje: string | null
}

class ResenaClientController extends ApiClient {
  /** Debe coincidir con ResenaModel.MAX_CARACTERES del backend. */
  static readonly MAX_CARACTERES = 500

  constructor() {
    super('/api/productos')
  }

  /** GET /api/productos/{id}/resenas (HU-01). */
  consultar(productoId: number): Promise<ListaResenas> {
    return this.get<ListaResenas>(`/${productoId}/resenas`)
  }

  /**
   * Validación local antes de publicar o actualizar (HU-10 / Sprint 2).
   * @returns mensaje de error o null si es válido
   */
  validar(texto: string, calificacion: number): string | null {
    const t = texto.trim()
    if (!t) return 'El comentario no puede estar vacío.'
    if (t.length > ResenaClientController.MAX_CARACTERES) return `Máximo ${ResenaClientController.MAX_CARACTERES} caracteres.`
    if (!Number.isInteger(calificacion) || calificacion < 1 || calificacion > 5) return 'Seleccione una calificación de 1 a 5.'
    return null
  }

  /** POST /api/productos/{id}/resenas (HU-10: requiere compra PAGADA). */
  insertar(productoId: number, texto: string, calificacion: number): Promise<RespuestaApi<Resena>> {
    return this.post(`/${productoId}/resenas`, { texto: texto.trim(), calificacion })
  }

  /** PUT /api/productos/{productoId}/resenas/{resenaId} — Sprint 2 (solo ESTUDIANTE autor). */
  actualizar(productoId: number, resenaId: number, texto: string, calificacion: number): Promise<RespuestaApi<Resena>> {
    return this.put(`/${productoId}/resenas/${resenaId}`, { texto: texto.trim(), calificacion })
  }

  /** DELETE /api/productos/{productoId}/resenas/{resenaId} — Sprint 2 (autor o ADMINISTRADOR). */
  eliminar(productoId: number, resenaId: number): Promise<RespuestaApi<null>> {
    return this.delete(`/${productoId}/resenas/${resenaId}`)
  }
}

export const resenaController = new ResenaClientController()
export const MAX_CARACTERES_RESENA = ResenaClientController.MAX_CARACTERES
