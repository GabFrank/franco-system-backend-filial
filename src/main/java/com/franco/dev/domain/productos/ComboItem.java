package com.franco.dev.domain.productos;

import com.franco.dev.config.Identifiable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;

/** Espejo de productos.combo_item: lo escribe el central y llega por replicacion. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "combo_item", schema = "productos")
public class ComboItem implements Identifiable<Long> {

    private static final long serialVersionUID = 1L;

    @Id
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "combo_id")
    private Combo combo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "presentacion_id")
    private Presentacion presentacion;

    private Double cantidad;
}
