package com.franco.dev.service.operaciones;

import com.franco.dev.domain.operaciones.MovimientoStock;
import com.franco.dev.domain.operaciones.MovimientoStockLote;
import com.franco.dev.domain.operaciones.VentaItem;
import com.franco.dev.domain.operaciones.dto.LotePreferidoDto;
import com.franco.dev.domain.operaciones.dto.StockLoteDto;
import com.franco.dev.domain.operaciones.enums.EstadoLote;
import com.franco.dev.domain.operaciones.enums.OrigenAsignacionLote;
import com.franco.dev.domain.productos.Producto;
import com.franco.dev.graphql.operaciones.input.VentaItemInput;
import com.franco.dev.graphql.operaciones.input.VentaItemLoteInput;
import com.franco.dev.service.financiero.BloqueoTransaccionalService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.modelmapper.ModelMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VentaLoteServiceTest {

    @Test
    void devuelveLaAsignacionSinTrazarPorLoQueFefoNoCubrio() {
        LoteFefoService.AsignacionLote r = VentaLoteService.faltanteSinTrazar(3.0, 0.0);

        assertNotNull(r);
        assertNull(r.getLoteId());
        assertEquals("SIN LOTE", r.getNumeroLote());
        assertEquals(3.0, (double) r.getCantidad());
    }

    @Test
    void cubrimientoParcialDejaSoloLaDiferencia() {
        LoteFefoService.AsignacionLote r = VentaLoteService.faltanteSinTrazar(6.0, 4.0);
        assertNotNull(r);
        assertEquals(2.0, (double) r.getCantidad());
    }

    @Test
    void noDevuelveNadaCuandoFefoCubrioTodo() {
        assertNull(VentaLoteService.faltanteSinTrazar(3.0, 3.0));
    }

    @Test
    void limpiaElDesglosePrevioAntesDeCalcularLaAsignacionFefo() {
        LoteFefoService loteFefoService = mock(LoteFefoService.class);
        MovimientoStockLoteService movimientoStockLoteService = mock(MovimientoStockLoteService.class);
        VentaLoteService service = new VentaLoteService(loteFefoService, movimientoStockLoteService);

        Producto producto = new Producto();
        producto.setId(1L);
        producto.setLote(true);

        VentaItem item = new VentaItem();
        item.setId(10L);
        item.setProducto(producto);
        item.setCantidad(5.0);

        MovimientoStock movimiento = new MovimientoStock();
        movimiento.setId(100L);
        movimiento.setSucursalId(24L);

        when(loteFefoService.asignarConPreferencia(anyLong(), anyLong(), anyDouble(), any()))
                .thenReturn(new ArrayList<>());
        when(movimientoStockLoteService.reemplazarDesglose(anyLong(), anyLong(), anyList()))
                .thenReturn(new ArrayList<>());

        service.registrarSalidaVenta(item, movimiento, null);

        InOrder orden = inOrder(movimientoStockLoteService, loteFefoService);
        orden.verify(movimientoStockLoteService).limpiarDesglose(movimiento);
        orden.verify(loteFefoService).asignarConPreferencia(anyLong(), anyLong(), anyDouble(), any());
    }

    // ------------------------------------------------------------ Origen de la asignación (#321)

    /** Stock: lote 7 con 10 unidades y lote 8 con 10. FEFO empieza por el 7. */
    private List<MovimientoStockLote> vender(double cantidad, Boolean loteAutomatico, LotePreferidoDto... lotes) {
        MovimientoStockLoteService ledger = mock(MovimientoStockLoteService.class);
        when(ledger.stockPorLote(anyLong(), anyLong())).thenReturn(Arrays.asList(saldo(7L), saldo(8L)));
        when(ledger.reemplazarDesglose(anyLong(), anyLong(), anyList())).thenAnswer(i -> i.getArgument(2));
        VentaLoteService service = new VentaLoteService(
                new LoteFefoService(ledger, mock(BloqueoTransaccionalService.class)), ledger);
        Producto producto = new Producto();
        producto.setId(1L);
        producto.setLote(true);
        VentaItem item = new VentaItem();
        item.setId(10L);
        item.setProducto(producto);
        item.setCantidad(cantidad);
        item.setLoteAutomatico(loteAutomatico);
        MovimientoStock movimiento = new MovimientoStock();
        movimiento.setId(100L);
        movimiento.setSucursalId(24L);
        return service.registrarSalidaVenta(item, movimiento, lotes.length == 0 ? null : Arrays.asList(lotes));
    }

    private StockLoteDto saldo(Long loteId) {
        StockLoteDto s = new StockLoteDto();
        s.setLoteId(loteId);
        s.setNumeroLote("L" + loteId);
        s.setEstado(EstadoLote.LIBERADO);
        s.setCantidadDisponible(10.0);
        return s;
    }

    private void verifica(List<MovimientoStockLote> filas, Object... esperado) {
        List<Object> real = new ArrayList<>();
        for (MovimientoStockLote f : filas) {
            real.addAll(Arrays.asList(f.getLote() != null ? f.getLote().getId() : null, f.getCantidad(), f.getOrigenAsignacion()));
        }
        assertEquals(Arrays.asList(esperado), real);
    }

    @Test
    void guardaElOrigenQueMandaElPosPorLote() {
        verifica(vender(5, false, new LotePreferidoDto(8L, 3.0, OrigenAsignacionLote.ELEGIDO),
                        new LotePreferidoDto(7L, 2.0, OrigenAsignacionLote.SUGERIDO)),
                8L, -3.0, OrigenAsignacionLote.ELEGIDO, 7L, -2.0, OrigenAsignacionLote.SUGERIDO);
    }

    @Test
    void selectorCerradoEsAutomatico() {
        verifica(vender(12, true), 7L, -10.0, OrigenAsignacionLote.AUTOMATICO, 8L, -2.0, OrigenAsignacionLote.AUTOMATICO);
    }

    @Test
    void loQueNoCubreLoElegidoEsCompletadoInclusoSinLote() {
        verifica(vender(25, false, new LotePreferidoDto(8L, 25.0, OrigenAsignacionLote.ELEGIDO)),
                8L, -10.0, OrigenAsignacionLote.ELEGIDO, 7L, -10.0, OrigenAsignacionLote.COMPLETADO,
                null, -5.0, OrigenAsignacionLote.COMPLETADO);
    }

    @Test
    void cargaElegidaMasCargaAutomaticaEnLaMismaLinea() {
        verifica(vender(2, true, new LotePreferidoDto(8L, 1.0, OrigenAsignacionLote.ELEGIDO)),
                8L, -1.0, OrigenAsignacionLote.ELEGIDO, 7L, -1.0, OrigenAsignacionLote.AUTOMATICO);
    }

    @Test
    void desktopViejoVendeIgualYQuedaSinDato() {
        verifica(vender(2, null), 7L, -2.0, null);
        verifica(vender(11, null, new LotePreferidoDto(8L, 11.0, null)), 8L, -10.0, null, 7L, -1.0, null);
    }

    /** ModelMapper mapea por nombre: la marca nueva no puede pisar producto.lote ni romper el mapeo. */
    @Test
    void elInputConLaMarcaSeMapeaSinTocarElProducto() {
        VentaItemInput input = new VentaItemInput();
        input.setProductoId(1L);
        input.setLoteAutomatico(true);
        VentaItemLoteInput lote = new VentaItemLoteInput();
        lote.setLoteId(7L);
        lote.setCantidad(1.0);
        lote.setOrigen(OrigenAsignacionLote.UNICO);
        input.setLotes(Arrays.asList(lote));

        VentaItem item = new ModelMapper().map(input, VentaItem.class);

        assertEquals(Boolean.TRUE, item.getLoteAutomatico());
        assertEquals(1L, (long) item.getProducto().getId());
        assertEquals(new Producto().getLote(), item.getProducto().getLote());
    }
}
