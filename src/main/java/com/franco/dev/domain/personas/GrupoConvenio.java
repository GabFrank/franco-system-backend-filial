package com.franco.dev.domain.personas;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Grupo de convenio (#735), tal como llega del central por replicacion. No es una entidad JPA: la filial lo
 * lee por JDBC ({@link com.franco.dev.service.personas.GrupoConvenioFuente}).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GrupoConvenio {
    private Long id;
    private String nombre;
    private BigDecimal descuentoTopePorcentaje;
    private BigDecimal limiteCredito;
    private Boolean activo;
}
