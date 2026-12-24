package com.franco.dev.graphql.operaciones;

import com.franco.dev.domain.operaciones.Venta;
import com.franco.dev.domain.operaciones.VentaItem;
import com.franco.dev.eventos.EventoEmisor;
import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.operaciones.MovimientoStock;
import com.franco.dev.domain.operaciones.enums.TipoMovimiento;
import com.franco.dev.service.financiero.CambioService;
import com.franco.dev.service.financiero.FacturaLegalItemService;
import com.franco.dev.service.operaciones.MovimientoStockService;
import com.franco.dev.service.operaciones.VentaItemService;
import com.franco.dev.service.operaciones.VentaLoteService;
import com.franco.dev.service.operaciones.VentaService;
import graphql.GraphQLException;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * deleteVentaItem: todo o nada en una sola transaccion, rechaza el item ya facturado (#295) y avisa solo si
 * borro. El aviso se anota en la misma transaccion: si el borrado se revierte, no sale.
 */
class VentaItemGraphQLEventoTest {

    private final VentaItemService service = mock(VentaItemService.class);
    private final MovimientoStockService movs = mock(MovimientoStockService.class);
    private final VentaService ventaService = mock(VentaService.class);
    private final CambioService cambio = mock(CambioService.class);
    private final EventoEmisor emisor = mock(EventoEmisor.class);
    private final FacturaLegalItemService facturaItems = mock(FacturaLegalItemService.class);
    private final VentaLoteService lotes = mock(VentaLoteService.class);
    private final VentaItemGraphQL g = new VentaItemGraphQL();

    VentaItemGraphQLEventoTest() {
        ReflectionTestUtils.setField(g, "service", service);
        ReflectionTestUtils.setField(g, "movimientoStockService", movs);
        ReflectionTestUtils.setField(g, "ventaService", ventaService);
        ReflectionTestUtils.setField(g, "cambioService", cambio);
        ReflectionTestUtils.setField(g, "eventoEmisor", emisor);
        ReflectionTestUtils.setField(g, "facturaLegalItemService", facturaItems);
        ReflectionTestUtils.setField(g, "ventaLoteService", lotes);
        when(cambio.findLastValorEnGsByMonedaIdOrDefault(anyLong(), anyDouble())).thenReturn(1.0);
        when(movs.findByReferencia(anyLong())).thenReturn(Collections.emptyList());
        when(service.findByVentaId(anyLong())).thenReturn(Collections.emptyList());
        when(emisor.encendido()).thenReturn(true);
    }

    private VentaItem item() {
        Venta v = new Venta();
        v.setId(123L);
        VentaItem vi = new VentaItem();
        vi.setId(9L);
        vi.setVenta(v);
        vi.setCantidad(2.0);
        vi.setPrecio(15000.0);
        return vi;
    }

    @Test
    void borraEnUnaSolaTransaccion() throws Exception {
        assertNotNull(VentaItemGraphQL.class.getMethod("deleteVentaItem", Long.class, Long.class).getAnnotation(Transactional.class));
    }

    @Test
    void unItemFacturadoSeRechazaSinTocarNada() {
        MovimientoStock ms = new MovimientoStock();
        ms.setTipoMovimiento(TipoMovimiento.VENTA);
        ms.setEstado(true);
        when(movs.findByReferencia(9L)).thenReturn(Collections.singletonList(ms));
        when(service.findById(9L)).thenReturn(Optional.of(item()));
        FacturaLegal factura = new FacturaLegal();
        factura.setNumeroFactura(4321);
        when(facturaItems.findFacturaVigenteDeVentaItem(9L)).thenReturn(factura);

        GraphQLException e = assertThrows(GraphQLException.class, () -> g.deleteVentaItem(9L, null));

        assertTrue(e.getMessage().contains("factura N° 4321"), e.getMessage());
        assertTrue(ms.getEstado());
        verify(movs, never()).saveAndSend(any(), any());
        verify(service, never()).deleteById(any());
        verifyNoInteractions(ventaService, emisor, lotes);
    }

    private MovimientoStock movimiento(TipoMovimiento tipo, boolean activo) {
        MovimientoStock ms = new MovimientoStock();
        ms.setTipoMovimiento(tipo);
        ms.setEstado(activo);
        return ms;
    }

    /** El desglose por lote se apaga junto con su movimiento; el resto no se toca (#328). */
    @Test
    void devuelveTambienElStockDelLote() {
        MovimientoStock venta = movimiento(TipoMovimiento.VENTA, true);
        MovimientoStock guardado = movimiento(TipoMovimiento.VENTA, false);
        MovimientoStock yaApagado = movimiento(TipoMovimiento.VENTA, false);
        MovimientoStock compra = movimiento(TipoMovimiento.COMPRA, true);
        when(movs.findByReferencia(9L)).thenReturn(Arrays.asList(venta, yaApagado, compra));
        when(movs.saveAndSend(venta, false)).thenReturn(guardado);
        when(service.findById(9L)).thenReturn(Optional.of(item()));
        when(service.deleteById(9L)).thenReturn(true);

        assertTrue(g.deleteVentaItem(9L, null));

        assertFalse(venta.getEstado());
        assertTrue(compra.getEstado());
        verify(lotes).cambiarEstado(same(guardado), eq(false));
        verifyNoMoreInteractions(lotes);
    }

    @Test
    @SuppressWarnings("unchecked")
    void avisaDespuesDelBorradoYDevuelveLoMismo() {
        when(service.findById(9L)).thenReturn(Optional.of(item()));
        when(service.deleteById(9L)).thenReturn(true);
        assertTrue(g.deleteVentaItem(9L, null));
        InOrder o = inOrder(service, emisor);
        o.verify(service).deleteById(9L);
        o.verify(emisor).emitir(eq("venta.item_eliminado"), eq("media"), isNull(), eq("venta/123"),
                argThat((Map<String, Object> d) -> Long.valueOf(123L).equals(d.get("venta_id")) && Double.valueOf(30000.0).equals(d.get("valor_total"))));
    }

    @Test
    void siElBorradoDevuelveFalseNoAvisaYDevuelveFalse() {
        when(service.findById(9L)).thenReturn(Optional.of(item()));
        when(service.deleteById(9L)).thenReturn(false);
        assertFalse(g.deleteVentaItem(9L, null));
        verifyNoInteractions(emisor);
    }

    @Test
    void itemInexistenteNoAvisa() {
        when(service.findById(9L)).thenReturn(Optional.empty());
        when(service.deleteById(9L)).thenReturn(false);
        assertFalse(g.deleteVentaItem(9L, null));
        verifyNoInteractions(emisor);
    }

    @Test
    void apagadoNoArmaNiEmite() {
        when(emisor.encendido()).thenReturn(false);
        when(service.findById(9L)).thenReturn(Optional.of(item()));
        when(service.deleteById(9L)).thenReturn(true);
        assertTrue(g.deleteVentaItem(9L, null));
        org.mockito.Mockito.verify(emisor, org.mockito.Mockito.never()).emitir(any(), any(), any(), any(), any());
    }

    @Test
    void unErrorAlArmarElAvisoNoCambiaElResultado() {
        when(service.findById(9L)).thenReturn(Optional.of(item()));
        when(service.deleteById(9L)).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalStateException("lazy")).when(emisor).emitir(any(), any(), any(), any(), any());
        assertTrue(g.deleteVentaItem(9L, null));
    }
}
