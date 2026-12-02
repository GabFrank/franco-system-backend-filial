package com.franco.dev.graphql.operaciones;

import com.franco.dev.domain.financiero.FormaPago;
import com.franco.dev.domain.financiero.PdvCaja;
import com.franco.dev.domain.operaciones.Cobro;
import com.franco.dev.domain.operaciones.Delivery;
import com.franco.dev.domain.operaciones.Venta;
import com.franco.dev.domain.operaciones.VentaItem;
import com.franco.dev.domain.productos.PrecioPorSucursal;
import com.franco.dev.graphql.financiero.input.VentaCreditoInput;
import com.franco.dev.graphql.operaciones.input.CobroDetalleInput;
import com.franco.dev.graphql.operaciones.input.DeliveryInput;
import com.franco.dev.graphql.operaciones.input.VentaInput;
import com.franco.dev.graphql.operaciones.input.VentaItemInput;
import com.franco.dev.service.financiero.FormaPagoService;
import com.franco.dev.service.financiero.PdvCajaService;
import com.franco.dev.service.operaciones.CobroDetalleService;
import com.franco.dev.service.operaciones.DeliveryService;
import com.franco.dev.service.operaciones.VentaDuplicadaCacheService;
import com.franco.dev.service.operaciones.VentaItemService;
import com.franco.dev.service.operaciones.VentaService;
import com.franco.dev.service.productos.PrecioClienteFuente;
import com.franco.dev.service.productos.PrecioClienteFuente.Reserva;
import com.franco.dev.service.productos.PrecioReservadoValidador;
import com.franco.dev.service.seguridad.AuditorUsuarioId;
import graphql.GraphQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.env.Environment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/**
 * Un precio reservado para clientes solo se guarda por convenio o con factura a un cliente
 * habilitado: el filial rechaza antes de escribir nada (SPEC-PRECIO-RESERVADO-CLIENTE.md).
 */
class VentaGraphQLPrecioReservadoTest {

    private static final String RESERVADO = "«PAN - UNIDAD»: precio reservado para ciertos clientes. Cobrá por "
            + "convenio o con factura a un cliente habilitado, o cambiá el precio.";

    @Mock private VentaService service;
    @Mock private PdvCajaService pdvCajaService;
    @Mock private DeliveryService deliveryService;
    @Mock private CobroDetalleService cobroDetalleService;
    @Mock private CobroDetalleGraphQL cobroDetalleGraphQL;
    @Mock private CobroGraphQL cobroGraphQL;
    @Mock private FormaPagoService formaPagoService;
    @Mock private VentaDuplicadaCacheService ventaDuplicadaCacheService;
    @Mock private AuditorUsuarioId auditorUsuarioId;
    @Mock private VentaItemService ventaItemService;
    @Mock private PrecioClienteFuente fuente;
    @Mock private Environment env;
    @InjectMocks private VentaGraphQL ventaGraphQL;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.initMocks(this);
        com.franco.dev.service.seguridad.AuditorUsuarioIdMocks.firmarElInput(auditorUsuarioId);
        when(formaPagoService.findById(1L)).thenReturn(Optional.of(formaPago("EFECTIVO")));
        when(formaPagoService.findById(3L)).thenReturn(Optional.of(formaPago("CONVENIO")));
        when(env.getProperty("precio.reservado.habilitado", "true")).thenReturn("true");
        // El precio 10 esta reservado para el cliente 55; el 20 es para todos.
        when(fuente.porPrecios(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return ids.contains(10L)
                    ? Collections.singletonList(new Reserva(10L, 55L, "PAN - UNIDAD"))
                    : Collections.emptyList();
        });
        ReflectionTestUtils.setField(ventaGraphQL, "precioReservadoValidador", new PrecioReservadoValidador(fuente, env));
    }

    private static FormaPago formaPago(String descripcion) {
        FormaPago f = new FormaPago();
        f.setDescripcion(descripcion);
        return f;
    }

    private static CobroDetalleInput linea(long formaPagoId) {
        CobroDetalleInput cd = new CobroDetalleInput();
        cd.setFormaPagoId(formaPagoId);
        cd.setDescuento(false);
        cd.setPago(true);
        cd.setValor(10000d);
        cd.setCambio(1d);
        return cd;
    }

    private static VentaCreditoInput creditoDe(Long clienteId) {
        VentaCreditoInput v = new VentaCreditoInput();
        v.setClienteId(clienteId);
        return v;
    }

    private static List<VentaItemInput> items(Long... precioIds) {
        List<VentaItemInput> lista = new ArrayList<>();
        for (Long id : precioIds) {
            VentaItemInput i = new VentaItemInput();
            i.setPrecioVentaId(id);
            lista.add(i);
        }
        return lista;
    }

    private static VentaInput ventaInput(Long clienteId) {
        VentaInput v = new VentaInput();
        v.setCajaId(1185L);
        v.setUsuarioId(7L);
        v.setClienteId(clienteId);
        return v;
    }

    /** La huella es lo primero que se escribe despues de las reglas: si se llega, la regla dejo pasar. */
    private void siguioDeLargo() {
        when(ventaDuplicadaCacheService.reservar(any(), any())).thenThrow(new IllegalStateException("siguio"));
    }

    private Venta saveVenta(Long clienteId, List<VentaItemInput> items, boolean facturar, VentaCreditoInput credito,
                            List<CobroDetalleInput> lineas) throws Exception {
        return ventaGraphQL.saveVenta(ventaInput(clienteId), items, null, lineas, false, facturar, null, null, null,
                credito, credito != null ? new ArrayList<>() : null, null, null);
    }

    private static String mensaje(Executable e) {
        return assertThrows(GraphQLException.class, e).getMessage();
    }

    // --- saveVenta ---

    @Test
    void efectivoConReservadoRechazaSinEscribir() {
        assertEquals(RESERVADO, mensaje(() -> saveVenta(null, items(20L, 10L), false, null,
                Collections.singletonList(linea(1L)))));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    @Test
    void efectivoSinReservadosSigueIgual() {
        siguioDeLargo();
        assertThrows(IllegalStateException.class, () -> saveVenta(null, items(20L, null), false, null,
                Collections.singletonList(linea(1L))));
    }

    @Test
    void facturaManualDelEscritorioConClienteHabilitadoPasa() {
        // "Finalizar con factura" (F12): el escritorio emite la factura antes y guarda la venta con
        // facturar=false y el cliente de la factura en la venta.
        siguioDeLargo();
        assertThrows(IllegalStateException.class, () -> saveVenta(55L, items(10L), false, null,
                Collections.singletonList(linea(1L))));
    }

    @Test
    void cobroRapidoSinClienteRechaza() {
        // F8: facturar=null y sin cliente (consumidor final).
        assertEquals(RESERVADO, mensaje(() -> ventaGraphQL.saveVenta(ventaInput(null), items(10L), null,
                Collections.singletonList(linea(1L)), false, null, null, null, null, null, null, null, null)));
    }

    @Test
    void convenioConClienteHabilitadoPasaLaValidacion() {
        siguioDeLargo();
        assertThrows(IllegalStateException.class, () -> saveVenta(null, items(10L), false, creditoDe(55L),
                Collections.singletonList(linea(3L))));
    }

    @Test
    void convenioConOtroClienteRechaza() {
        assertEquals(RESERVADO, mensaje(() -> saveVenta(null, items(10L), false, creditoDe(56L),
                Collections.singletonList(linea(3L)))));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    @Test
    void facturaConClienteHabilitadoPasa() {
        siguioDeLargo();
        assertThrows(IllegalStateException.class, () -> saveVenta(55L, items(10L), true, null,
                Collections.singletonList(linea(1L))));
    }

    @Test
    void reintentoFacturaConClienteHabilitadoPasa() {
        // #473: el primer envio sin cliente se rechaza; el reenvio con el cliente elegido y facturar=true pasa.
        assertEquals(RESERVADO, mensaje(() -> saveVenta(0L, items(10L), true, null,
                Collections.singletonList(linea(1L)))));
        siguioDeLargo();
        assertThrows(IllegalStateException.class, () -> saveVenta(55L, items(10L), true, null,
                Collections.singletonList(linea(1L))));
    }

    @Test
    void facturaConOtroClienteRechaza() {
        assertEquals(RESERVADO, mensaje(() -> saveVenta(56L, items(10L), true, null,
                Collections.singletonList(linea(1L)))));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    // --- saveVentaDelivery ---

    private void ventaDelivery(Long... precioIds) {
        ventaDeliveryDe(null, precioIds);
    }

    private void ventaDeliveryDe(Long clienteId, Long... precioIds) {
        Delivery d = new Delivery();
        d.setId(10L);
        when(deliveryService.findById(10L)).thenReturn(Optional.of(d));
        Venta v = new Venta();
        v.setId(5L);
        v.setCaja(new PdvCaja());
        v.setDelivery(d);
        Cobro c = new Cobro();
        c.setId(30L);
        v.setCobro(c);
        if (clienteId != null) {
            com.franco.dev.domain.personas.Cliente cl = new com.franco.dev.domain.personas.Cliente();
            cl.setId(clienteId);
            v.setCliente(cl);
        }
        when(service.findById(5L)).thenReturn(Optional.of(v));
        when(cobroDetalleService.findByCobroId(30L)).thenReturn(Collections.emptyList());
        List<VentaItem> guardados = new ArrayList<>();
        for (Long id : precioIds) {
            VentaItem vi = new VentaItem();
            PrecioPorSucursal p = new PrecioPorSucursal();
            p.setId(id);
            vi.setPrecioVenta(p);
            guardados.add(vi);
        }
        guardados.add(new VentaItem()); // item sin precio (envase, venta vieja): no rompe
        when(ventaItemService.findByVentaId(5L)).thenReturn(guardados);
    }

    private Venta saveVentaDelivery(List<CobroDetalleInput> lineas, VentaCreditoInput credito) {
        VentaInput vi = new VentaInput();
        vi.setId(5L);
        DeliveryInput di = new DeliveryInput();
        di.setId(10L);
        return ventaGraphQL.saveVentaDelivery(vi, di, lineas, credito, new ArrayList<>());
    }

    @Test
    void deliveryConReservadoSinConvenioRechaza() {
        ventaDelivery(10L);
        assertEquals(RESERVADO, mensaje(() -> saveVentaDelivery(Collections.singletonList(linea(1L)), null)));
        verifyNoInteractions(cobroDetalleGraphQL);
    }

    @Test
    void deliveryConReservadoPorConvenioHabilitadoPasaLaRegla() {
        ventaDelivery(10L);
        // Sigue de largo hasta guardar las lineas (falla mas adelante por los mocks, no por la regla).
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> saveVentaDelivery(Collections.singletonList(linea(3L)), creditoDe(55L)));
        assertNotEquals(RESERVADO, e.getMessage());
    }

    @Test
    void deliveryConClienteHabilitadoEnLaVentaPasaLaRegla() {
        ventaDeliveryDe(55L, 10L);
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> saveVentaDelivery(Collections.singletonList(linea(1L)), null));
        assertNotEquals(RESERVADO, e.getMessage());
    }

    @Test
    void deliveryConOtroClienteEnLaVentaRechaza() {
        ventaDeliveryDe(56L, 10L);
        assertEquals(RESERVADO, mensaje(() -> saveVentaDelivery(Collections.singletonList(linea(1L)), null)));
    }
}
