package com.franco.dev.graphql.operaciones;

import com.franco.dev.service.operaciones.MonedaVenta;
import com.franco.dev.domain.financiero.Cambio;
import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.operaciones.MovimientoStock;
import com.franco.dev.domain.operaciones.Venta;
import com.franco.dev.domain.operaciones.VentaItem;
import com.franco.dev.domain.operaciones.enums.TipoMovimiento;
import com.franco.dev.domain.operaciones.dto.LotePreferidoDto;
import com.franco.dev.graphql.operaciones.input.VentaItemInput;
import com.franco.dev.domain.financiero.Moneda;
import com.franco.dev.service.financiero.FacturaLegalItemService;
import com.franco.dev.service.financiero.MonedaService;
import com.franco.dev.service.operaciones.RastroPrecio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.math.BigDecimal;
import com.franco.dev.graphql.operaciones.input.VentaItemLoteInput;
import com.franco.dev.service.financiero.CambioService;
import com.franco.dev.service.operaciones.MovimientoStockService;
import com.franco.dev.eventos.EventoEmisor;
import com.franco.dev.eventos.EventosVenta;
import com.franco.dev.service.operaciones.VentaItemService;
import com.franco.dev.service.operaciones.VentaLoteService;
import com.franco.dev.service.operaciones.VentaService;
import com.franco.dev.service.personas.UsuarioService;
import com.franco.dev.service.productos.PrecioPorSucursalService;
import com.franco.dev.service.productos.PresentacionService;
import com.franco.dev.service.productos.ProductoService;
import graphql.GraphQLException;
import graphql.kickstart.tools.GraphQLMutationResolver;
import graphql.kickstart.tools.GraphQLQueryResolver;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class VentaItemGraphQL implements GraphQLQueryResolver, GraphQLMutationResolver {


    @Autowired
    private VentaItemService service;

    private static final Logger log = LoggerFactory.getLogger(VentaItemGraphQL.class);

    @Autowired
    private MonedaService monedaService;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private VentaService ventaService;

    @Autowired
    private PresentacionService presentacionService;

    @Autowired
    private ProductoService productoService;

    @Autowired
    private CambioService cambioService;

    @Autowired
    private PrecioPorSucursalService precioPorSucursalService;

    @Autowired
    private MovimientoStockService movimientoStockService;

    @Autowired
    private EventoEmisor eventoEmisor;

    @Autowired
    private FacturaLegalItemService facturaLegalItemService;

    @Autowired
    private VentaLoteService ventaLoteService;

    public Optional<VentaItem> ventaItem(Long id, Long sucId) {
        return service.findById(id);
    }

    public List<VentaItem> ventaItems(int page, int size, Long sucId) {
        Pageable pageable = PageRequest.of(page, size);
        return service.findAll(pageable);
    }

    // public List<VentaItem> ventaItemSearch(String texto){
    // return service.findByAll(texto);
    // }

    /**
     * Transaccional para que el ítem, su movimiento de stock y el desglose por lote se guarden o se
     * reviertan juntos: el desktop agrega así los ítems de un delivery, y sin transacción de afuera cada
     * paso commiteaba por su lado (los overrides de VentaItemService no heredan la anotación de
     * CrudService). Si vencía la espera del lock de saldo (#185) quedaba el ítem sin desglose.
     */
    @Transactional
    public VentaItem saveVentaItem(VentaItemInput input) {
        ModelMapper m = new ModelMapper();
        Venta venta = ventaService.findById(input.getVentaId()).orElse(null);
        VentaItem e = m.map(input, VentaItem.class);
        if (e.getUsuario() != null)
            e.setUsuario(venta.getUsuario());
        if (e.getProducto() != null)
            e.setProducto(productoService.findById(input.getProductoId()).orElse(null));
        if (e.getPresentacion() != null)
            e.setPresentacion(presentacionService.findById(input.getPresentacionId()).orElse(null));
        if (e.getVenta() != null)
            e.setVenta(venta);
        if (e.getPrecioVenta() != null)
            e.setPrecioVenta(precioPorSucursalService.findById(input.getPrecioVentaId()).orElse(null));
        // Se setea explicitamente y no via ModelMapper: son tipos distintos (input -> dto) y el
        // campo es transiente, solo viaja hasta VentaLoteService.
        e.setLotesPreferidos(mapearLotesPreferidos(input));
        e.setLoteAutomatico(input.getLoteAutomatico());
        e.setComboId(input.getComboId());
        e.setComboCantidad(input.getComboId() != null ? input.getComboCantidad() : null);
        aplicarRastroPrecio(e, input);
        e = service.saveAndSend(e, false);
        return e;
    }

    /**
     * El rastro de la conversion del precio de lista (V110.5): se guarda tal cual lo manda el PDV, y si
     * el precio cobrado no da con el rastro queda RASTRO_PRECIO_DISTINTO en el log. No se rechaza: es
     * una venta ya cobrada. Sin rastro, el item es como siempre.
     */
    void aplicarRastroPrecio(VentaItem e, VentaItemInput input) {
        e.setPrecioMoneda(null);
        e.setPrecioLista(null);
        e.setPrecioCotizacion(null);
        // Venta en otra moneda que la de la empresa (V111.5): el precio cobrado en esa moneda, y precio
        // como su equivalente. Sin moneda en la venta, el item es como siempre.
        Moneda monedaVenta = e.getVenta() != null ? e.getVenta().getMoneda() : null;
        e.setPrecioEnMoneda(monedaVenta != null ? MonedaVenta.aBigDecimal(input.getPrecioEnMoneda()) : null);
        if (monedaVenta != null) {
            controlarEquivalente(e, input);
        }
        if (input.getPrecioMonedaId() == null || input.getPrecioLista() == null || input.getPrecioCotizacion() == null) {
            return;
        }
        e.setPrecioMoneda(monedaService.findById(input.getPrecioMonedaId()).orElse(null));
        e.setPrecioLista(BigDecimal.valueOf(input.getPrecioLista()));
        e.setPrecioCotizacion(BigDecimal.valueOf(input.getPrecioCotizacion()));
        // El rastro convierte a la moneda en que se cobra: la de la venta si la tiene, si no la de la empresa.
        Double cobrado = e.getPrecioEnMoneda() != null ? input.getPrecioEnMoneda() : input.getPrecio();
        int decimales = monedaVenta != null && e.getPrecioEnMoneda() != null
                ? MonedaVenta.decimales(monedaVenta) : MonedaVenta.decimales(principal());
        BigDecimal esperado = RastroPrecio.esperado(input.getPrecioLista(), input.getPrecioCotizacion(), decimales);
        if (!RastroPrecio.coincide(cobrado, esperado, decimales)) {
            log.warn("RASTRO_PRECIO_DISTINTO venta={} producto={} precio={} lista={} cotizacion={} esperado={}",
                    input.getVentaId(), input.getProductoId(), cobrado, input.getPrecioLista(),
                    input.getPrecioCotizacion(), esperado);
        }
    }

    /** precio (moneda de la empresa) tiene que ser precio_en_moneda por la cotizacion de la venta. */
    private void controlarEquivalente(VentaItem e, VentaItemInput input) {
        int decimales = MonedaVenta.decimales(principal());
        BigDecimal calculado = MonedaVenta.equivalente(e.getPrecioEnMoneda(), e.getVenta().getCotizacion(), decimales);
        if (calculado == null || !MonedaVenta.coincide(input.getPrecio(), calculado, decimales, 1)) {
            log.warn("PRECIO_EQUIVALENTE_DISTINTO venta={} producto={} precio={} precioEnMoneda={} cotizacion={} calculado={}",
                    input.getVentaId(), input.getProductoId(), input.getPrecio(), input.getPrecioEnMoneda(),
                    e.getVenta().getCotizacion(), calculado);
        }
    }

    private Moneda principal() {
        try {
            return monedaService.principal();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /**
     * Traduce los lotes elegidos por el cajero al DTO de dominio. Null o vacío deja el campo en
     * null, que es lo que VentaLoteService interpreta como FEFO puro.
     */
    private List<LotePreferidoDto> mapearLotesPreferidos(VentaItemInput input) {
        if (input.getLotes() == null || input.getLotes().isEmpty()) {
            return null;
        }
        List<LotePreferidoDto> preferidos = new ArrayList<>();
        for (VentaItemLoteInput lote : input.getLotes()) {
            if (lote == null || lote.getLoteId() == null) continue;
            preferidos.add(new LotePreferidoDto(lote.getLoteId(), lote.getCantidad(), lote.getOrigen()));
        }
        return preferidos.isEmpty() ? null : preferidos;
    }

    public void calcularTotalVenta(Venta venta) {
        List<VentaItem> ventaItemList = service.findByVentaId(venta.getId());
        // Divisor seguro: si no hay cotización de REAL/DÓLAR, usar 1.0 para no
        // abortar el cálculo (NPE / división por cero). Solo afecta los
        // subtotales informativos en moneda extranjera, nunca el total en Gs.
        Double cambioRs = cambioService.findLastValorEnGsByMonedaIdOrDefault((long) 2, 1.0);
        Double cambioDs = cambioService.findLastValorEnGsByMonedaIdOrDefault((long) 3, 1.0);
        Double totalGs = 0.0;
        for (VentaItem vi : ventaItemList) {
            totalGs += vi.getPrecio() * vi.getCantidad();
        }
        Double totalRs = totalGs / cambioRs;
        Double totalDs = totalGs / cambioDs;
        venta.setTotalGs(totalGs);
        venta.setTotalRs(totalRs);
        venta.setTotalDs(totalDs);
        ventaService.saveAndSend(venta, false);
    }

    /**
     * Todo o nada: la devolucion del stock, el borrado y el total de la venta van en una sola transaccion.
     * Un item que ya esta en una factura vigente no se borra: el stock volvia y la factura quedaba con una
     * linea sin item, o el borrado fallaba con el stock ya devuelto, segun la FK de cada base (#295).
     */
    @Transactional
    public Boolean deleteVentaItem(Long id, Long sucId) {
        VentaItem ventaItem = service.findById(id).orElse(null);
        Venta venta = null;
        if (ventaItem != null) {
            FacturaLegal factura = facturaLegalItemService.findFacturaVigenteDeVentaItem(id);
            if (factura != null) {
                throw new GraphQLException("El ítem está en la factura N° " + factura.getNumeroFactura()
                        + ". Para eliminarlo, primero cancelá esa factura en Facturas legales.");
            }
            venta = ventaItem.getVenta();
            
            // Antes de eliminar el VentaItem, desactivar todos los movimientos de stock asociados
            // para evitar que queden movimientos huérfanos
            List<MovimientoStock> movimientosStock = movimientoStockService.findByReferencia(id);
            
            for (MovimientoStock ms : movimientosStock) {
                // Solo desactivar movimientos de tipo VENTA para este venta_item
                if (ms.getTipoMovimiento() == TipoMovimiento.VENTA 
                    && ms.getEstado() != null && ms.getEstado()) {
                    ms.setEstado(false);
                    MovimientoStock guardado = movimientoStockService.saveAndSend(ms, false);
                    // El soft delete del padre no dispara el ON DELETE CASCADE: hay que apagar las hijas (#328).
                    ventaLoteService.cambiarEstado(guardado, false);
                }
            }
        }
        Boolean ok = service.deleteById(id);
        if (venta != null)
            calcularTotalVenta(venta);
        // Aviso venta.item_eliminado recien con el borrado hecho y en esta misma TX: si el borrado se revierte,
        // el aviso tampoco sale. Se anota con savepoint, asi que un fallo del aviso no cambia el resultado.
        // Apagado no arma nada; armar el aviso (relaciones LAZY) nunca cambia el resultado del borrado.
        if (Boolean.TRUE.equals(ok) && ventaItem != null && eventoEmisor.encendido()) {
            try {
                eventoEmisor.emitir("venta.item_eliminado", "media",
                        ventaItem.getUsuario() != null ? ventaItem.getUsuario().getId() : null,
                        venta != null ? "venta/" + venta.getId() : "venta-item/" + id,
                        EventosVenta.itemEliminado(ventaItem, venta));
            } catch (RuntimeException e) {
                log.warn("[eventos] no se pudo armar venta.item_eliminado del item {}: {}", id, e.toString());
            }
        }
        return ok;
    }

    public Long countVentaItem() {
        return service.count();
    }

    public List<VentaItem> saveVentaItemList(List<VentaItemInput> ventaItemInputList, Long ventaId) {
        int index = 0;
        List<VentaItem> ventaItemList = new ArrayList<>();
        for (VentaItemInput v : ventaItemInputList) {
            v.setVentaId(ventaId);
            v.setActivo(true);
            VentaItem vi = saveVentaItem(v);
            ventaItemList.add(vi);
            index++;
        }
        return ventaItemList;
    }

    /** La cancelacion y su aviso venta.items_cancelados van en una sola TX (fase 2, #246). */
    @Transactional
    public Boolean cancelarVentaItens(Long id, Long sucId) {
        List<VentaItem> ventaItemList = service.findByVentaId(id);
        List<VentaItem> cancelados = new ArrayList<>();
        for (VentaItem vi : ventaItemList) {
            if (!Boolean.FALSE.equals(vi.getActivo())) cancelados.add(vi);
            vi.setActivo(false);
            service.saveAndSend(vi, false);
        }
        if (!cancelados.isEmpty()) {
            Venta venta = ventaService.findById(id).orElse(null);
            Long cajaId = venta != null && venta.getCaja() != null ? venta.getCaja().getId() : null;
            eventoEmisor.emitirProyeccion("venta.items_cancelados", "media",
                    venta != null && venta.getUsuario() != null ? venta.getUsuario().getId() : null,
                    "venta/" + (venta != null ? venta.getSucursalId() + "/" : "") + id,
                    () -> EventosVenta.itemsCancelados(id, venta, cancelados),
                    () -> {
                        java.util.Map<String, Object> a = new java.util.LinkedHashMap<>();
                        a.put("caja_id", cajaId);
                        return a;
                    });
        }
        return true;
    }

    public List<VentaItem> ventaItemListPorVentaId(Long id, Long sucId) {
        return service.findByVentaId(id);
    }

}
