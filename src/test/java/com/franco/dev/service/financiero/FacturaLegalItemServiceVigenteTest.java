package com.franco.dev.service.financiero;

import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.FacturaLegalItem;
import com.franco.dev.repository.financiero.FacturaLegalItemRepository;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Que factura frena el borrado de un item (#295): la vigente; una cancelada no. */
class FacturaLegalItemServiceVigenteTest {

    private final FacturaLegalItemRepository repo = mock(FacturaLegalItemRepository.class);
    private final FacturaLegalItemService service = new FacturaLegalItemService(repo);

    private FacturaLegalItem linea(Integer numero, Boolean activo) {
        FacturaLegal f = new FacturaLegal();
        f.setNumeroFactura(numero);
        f.setActivo(activo);
        FacturaLegalItem i = new FacturaLegalItem();
        i.setFacturaLegal(f);
        return i;
    }

    @Test
    void devuelveLaVigenteYSalteaLaCancelada() {
        when(repo.findByVentaItemId(9L)).thenReturn(Arrays.asList(linea(1, false), linea(2, true)));
        assertEquals(2, service.findFacturaVigenteDeVentaItem(9L).getNumeroFactura());
    }

    @Test
    void sinActivoCuentaComoVigente() {
        when(repo.findByVentaItemId(9L)).thenReturn(Collections.singletonList(linea(3, null)));
        assertEquals(3, service.findFacturaVigenteDeVentaItem(9L).getNumeroFactura());
    }

    @Test
    void soloCanceladaOSinFacturaDaNull() {
        when(repo.findByVentaItemId(9L)).thenReturn(Collections.singletonList(linea(1, false)));
        assertNull(service.findFacturaVigenteDeVentaItem(9L));
        when(repo.findByVentaItemId(9L)).thenReturn(Collections.emptyList());
        assertNull(service.findFacturaVigenteDeVentaItem(9L));
    }
}
