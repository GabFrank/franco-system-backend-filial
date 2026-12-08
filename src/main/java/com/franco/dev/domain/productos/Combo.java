package com.franco.dev.domain.productos;

import com.franco.dev.config.Identifiable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.LocalDateTime;

/** Espejo de productos.combo: lo escribe el central y llega por replicacion. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "combo", schema = "productos")
public class Combo implements Identifiable<Long> {

    private static final long serialVersionUID = 1L;

    @Id
    private Long id;

    private String codigo;

    private String descripcion;

    private Boolean activo;

    @Column(name = "todas_sucursales")
    private Boolean todasSucursales;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;

    /** Precio del combo en guaranies; null = la suma de sus productos. El PDV reparte la rebaja por linea. */
    private Double precio;
}
