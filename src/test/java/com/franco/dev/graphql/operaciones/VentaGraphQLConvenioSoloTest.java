package com.franco.dev.graphql.operaciones;

import com.franco.dev.domain.financiero.FormaPago;
import com.franco.dev.domain.financiero.PdvCaja;
import com.franco.dev.domain.operaciones.Cobro;
import com.franco.dev.domain.operaciones.CobroDetalle;
import com.franco.dev.domain.operaciones.Delivery;
import com.franco.dev.domain.operaciones.Venta;
import com.franco.dev.graphql.financiero.input.VentaCreditoInput;
import com.franco.dev.graphql.operaciones.input.CobroDetalleInput;
import com.franco.dev.graphql.operaciones.input.DeliveryInput;
import com.franco.dev.graphql.operaciones.input.VentaInput;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.service.financiero.ConfiguracionCobroService;
import com.franco.dev.service.financiero.FormaPagoService;
import com.franco.dev.service.financiero.TopeDescuentoFacturaValidator;
import com.franco.dev.service.financiero.PdvCajaService;
import com.franco.dev.service.operaciones.CobroDetalleService;
import com.franco.dev.service.operaciones.DeliveryService;
import com.franco.dev.service.operaciones.VentaDuplicadaCacheService;
import com.franco.dev.service.operaciones.VentaService;
import com.franco.dev.service.personas.ClienteService;
import com.franco.dev.service.seguridad.AuditorUsuarioId;
import graphql.GraphQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Una venta por convenio se paga solo por convenio y sin descuento: el filial rechaza antes de escribir nada. */
class VentaGraphQLConvenioSoloTest {

    private static final String MEZCLA = "El convenio solo se puede usar como \u00fanica forma de pago.";
    private static final String DESCUENTO = "No se puede aplicar descuento a una venta por convenio.";

    @Mock private VentaService service;
    @Mock private PdvCajaService pdvCajaService;
    @Mock private DeliveryService deliveryService;
    @Mock private CobroDetalleService cobroDetalleService;
    @Mock private CobroDetalleGraphQL cobroDetalleGraphQL;
    @Mock private CobroGraphQL cobroGraphQL;
    @Mock private FormaPagoService formaPagoService;
    @Mock private VentaDuplicadaCacheService ventaDuplicadaCacheService;
    @Mock private com.franco.dev.service.productos.PrecioReservadoValidador precioReservadoValidador;
    @Mock private com.franco.dev.service.operaciones.VentaItemService ventaItemService;
    @Mock private AuditorUsuarioId auditorUsuarioId;
    @Mock private ClienteService clienteService;
    @Mock private ConfiguracionCobroService configuracionCobroService;
    @Mock private com.franco.dev.service.personas.GrupoConvenioFuente grupoConvenioFuente;
    @InjectMocks private VentaGraphQL ventaGraphQL;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.initMocks(this);
        com.franco.dev.service.seguridad.AuditorUsuarioIdMocks.firmarElInput(auditorUsuarioId);
        when(formaPagoService.findById(1L)).thenReturn(Optional.of(formaPago("EFECTIVO")));
        when(formaPagoService.findById(2L)).thenReturn(Optional.of(formaPago("TARJETA")));
        when(formaPagoService.findById(3L)).thenReturn(Optional.of(formaPago("CONVENIO")));
        // El tope del cliente se lee de verdad (con el cliente mockeado): misma lectura que la factura.
        ReflectionTestUtils.setField(ventaGraphQL, "topeDescuentoValidator",
                new TopeDescuentoFacturaValidator(clienteService, configuracionCobroService, grupoConvenioFuente));
        when(clienteService.findById(5L)).thenReturn(Optional.of(cliente(new BigDecimal("10"))));
        when(clienteService.findById(6L)).thenReturn(Optional.of(cliente(null)));
    }

    private static Cliente cliente(BigDecimal tope) {
        Cliente c = new Cliente();
        c.setDescuentoTopePorcentaje(tope);
        return c;
    }

    private static FormaPago formaPago(String descripcion) {
        FormaPago f = new FormaPago();
        f.setDescripcion(descripcion);
        return f;
    }

    private static CobroDetalleInput linea(long formaPagoId, boolean descuento) {
        CobroDetalleInput cd = new CobroDetalleInput();
        cd.setFormaPagoId(formaPagoId);
        cd.setDescuento(descuento);
        cd.setPago(!descuento);
        return cd;
    }

    private static CobroDetalleInput linea(long formaPagoId, boolean descuento, double valor) {
        CobroDetalleInput cd = linea(formaPagoId, descuento);
        cd.setValor(valor);
        cd.setCambio(1d);
        return cd;
    }

    private static VentaCreditoInput creditoDe(Long clienteId) {
        VentaCreditoInput v = new VentaCreditoInput();
        v.setClienteId(clienteId);
        return v;
    }

    private static String mensaje(Executable e) {
        return assertThrows(GraphQLException.class, e).getMessage();
    }

    // --- la regla ---

    @Test
    void soloConvenioPasa() {
        assertDoesNotThrow(() -> VentaGraphQL.exigirConvenioSolo(Arrays.asList("CONVENIO"), false, 0d, 0d, null));
    }

    @Test
    void convenioConOtraFormaEnCualquierOrdenSeRechaza() {
        assertEquals(MEZCLA, mensaje(() -> VentaGraphQL.exigirConvenioSolo(Arrays.asList("CONVENIO", "EFECTIVO"), false, 0d, 0d, null)));
        assertEquals(MEZCLA, mensaje(() -> VentaGraphQL.exigirConvenioSolo(Arrays.asList("TARJETA", "CONVENIO"), false, 0d, 0d, null)));
    }

    @Test
    void formaDePagoDesconocidaSeRechaza() {
        assertEquals(MEZCLA, mensaje(() -> VentaGraphQL.exigirConvenioSolo(Arrays.asList("CONVENIO", null), false, 0d, 0d, null)));
    }

    @Test
    void convenioConDescuentoSeRechaza() {
        assertEquals(DESCUENTO, mensaje(() -> VentaGraphQL.exigirConvenioSolo(Arrays.asList("CONVENIO"), true, 0d, 0d, null)));
    }

    // --- saveVenta ---

    private VentaInput ventaInput() {
        VentaInput v = new VentaInput();
        v.setCajaId(1185L);
        v.setUsuarioId(7L);
        return v;
    }

    private Venta saveVenta(List<CobroDetalleInput> lineas, VentaCreditoInput credito, List cuotas) throws Exception {
        return ventaGraphQL.saveVenta(ventaInput(), new ArrayList<>(), null, lineas, false, false, null, null, null,
                credito, cuotas, null, null);
    }

    @Test
    void saveVentaConvenioMasEfectivoSeRechazaSinEscribir() {
        List<CobroDetalleInput> lineas = Arrays.asList(linea(1L, false), linea(3L, false));
        assertEquals(MEZCLA, mensaje(() -> saveVenta(lineas, new VentaCreditoInput(), new ArrayList<>())));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    @Test
    void saveVentaConvenioConDescuentoSeRechazaSinEscribir() {
        List<CobroDetalleInput> lineas = Arrays.asList(linea(3L, false), linea(1L, true));
        assertEquals(DESCUENTO, mensaje(() -> saveVenta(lineas, new VentaCreditoInput(), new ArrayList<>())));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    @Test
    void saveVentaSinCreditoNoValida() throws Exception {
        // Sin cuotas el filial no guarda credito: tampoco valida (misma condicion).
        when(ventaDuplicadaCacheService.reservar(any(), any())).thenThrow(new IllegalStateException("siguio"));
        List<CobroDetalleInput> lineas = Arrays.asList(linea(1L, false), linea(1L, true));
        assertThrows(IllegalStateException.class, () -> saveVenta(lineas, null, null));
        assertThrows(IllegalStateException.class, () -> saveVenta(lineas, new VentaCreditoInput(), null));
    }

    // --- convenio con el descuento del cliente (tope propio 10%) ---

    /** Para comprobar que la regla dejo pasar: la huella es lo primero que se escribe despues. */
    private void siguioDeLargo() {
        when(ventaDuplicadaCacheService.reservar(any(), any())).thenThrow(new IllegalStateException("siguio"));
    }

    @Test
    void convenioConDescuentoDentroDelTopeDelClientePasa() {
        siguioDeLargo();
        // 100.000 sin descontar: 10.000 de descuento (el tope justo) y 90.000 por convenio.
        List<CobroDetalleInput> lineas = Arrays.asList(linea(3L, false, 90000), linea(1L, true, 10000));
        assertThrows(IllegalStateException.class, () -> saveVenta(lineas, creditoDe(5L), new ArrayList<>()));
    }

    @Test
    void convenioConDescuentoYClienteSinTopeConGrupoConTopePasa() {
        // #735: el cliente 6 no tiene tope propio, pero su grupo principal (Bodega, 10%) habilita el descuento.
        when(grupoConvenioFuente.principalActivo(6L)).thenReturn(Optional.of(
                new com.franco.dev.domain.personas.GrupoConvenio(3L, "Bodega", new BigDecimal("10"), null, true)));
        siguioDeLargo();
        List<CobroDetalleInput> lineas = Arrays.asList(linea(3L, false, 90000), linea(1L, true, 10000));
        assertThrows(IllegalStateException.class, () -> saveVenta(lineas, creditoDe(6L), new ArrayList<>()));
    }

    @Test
    void convenioConDescuentoDentroDeLaToleranciaPasa() {
        siguioDeLargo();
        List<CobroDetalleInput> lineas = Arrays.asList(linea(3L, false, 89999), linea(1L, true, 10001));
        assertThrows(IllegalStateException.class, () -> saveVenta(lineas, creditoDe(5L), new ArrayList<>()));
    }

    @Test
    void convenioConDescuentoSobreElTopeDelClienteSeRechaza() {
        List<CobroDetalleInput> lineas = Arrays.asList(linea(3L, false, 88000), linea(1L, true, 12000));
        assertEquals("El descuento supera el tope de 10%.",
                mensaje(() -> saveVenta(lineas, creditoDe(5L), new ArrayList<>())));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    @Test
    void convenioConDescuentoYClienteSinTopeSeRechazaComoAntes() {
        List<CobroDetalleInput> lineas = Arrays.asList(linea(3L, false, 95000), linea(1L, true, 5000));
        assertEquals(DESCUENTO, mensaje(() -> saveVenta(lineas, creditoDe(6L), new ArrayList<>())));
        assertEquals(DESCUENTO, mensaje(() -> saveVenta(lineas, creditoDe(99L), new ArrayList<>())));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    @Test
    void convenioConDescuentoDelClienteYOtraFormaDePagoSeRechaza() {
        List<CobroDetalleInput> lineas = Arrays.asList(
                linea(3L, false, 50000), linea(1L, false, 45000), linea(1L, true, 5000));
        assertEquals(MEZCLA, mensaje(() -> saveVenta(lineas, creditoDe(5L), new ArrayList<>())));
        verifyNoInteractions(ventaDuplicadaCacheService, cobroGraphQL);
    }

    @Test
    void convenioSinDescuentoSigueIgual() {
        siguioDeLargo();
        assertThrows(IllegalStateException.class,
                () -> saveVenta(Collections.singletonList(linea(3L, false, 100000)), creditoDe(6L), new ArrayList<>()));
        assertEquals(MEZCLA, mensaje(() -> saveVenta(
                Arrays.asList(linea(3L, false, 50000), linea(2L, false, 50000)), creditoDe(5L), new ArrayList<>())));
        // Sin descuento no se consulta el tope del cliente.
        verify(clienteService, never()).findById(any());
    }

    @Test
    void reglaConDescuentoEnMonedaDeLaEmpresa() {
        BigDecimal diez = new BigDecimal("10");
        assertDoesNotThrow(() -> VentaGraphQL.exigirConvenioSolo(Arrays.asList("CONVENIO"), true, 10000d, 100000d, diez));
        assertEquals("El descuento supera el tope de 10%.", mensaje(() ->
                VentaGraphQL.exigirConvenioSolo(Arrays.asList("CONVENIO"), true, 10101d, 100000d, diez)));
    }

    // --- saveVentaDelivery ---

    private Venta ventaDelivery(List<CobroDetalle> guardadas) {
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
        when(service.findById(5L)).thenReturn(Optional.of(v));
        when(cobroDetalleService.findByCobroId(30L)).thenReturn(guardadas);
        return v;
    }

    private Venta saveVentaDelivery(List<CobroDetalleInput> lineas, VentaCreditoInput credito) {
        VentaInput vi = new VentaInput();
        vi.setId(5L);
        DeliveryInput di = new DeliveryInput();
        di.setId(10L);
        return ventaGraphQL.saveVentaDelivery(vi, di, lineas, credito, new ArrayList<>());
    }

    private static CobroDetalle guardada(String formaPago, boolean descuento) {
        CobroDetalle cd = new CobroDetalle();
        cd.setFormaPago(formaPago(formaPago));
        cd.setDescuento(descuento);
        return cd;
    }

    @Test
    void deliveryConEfectivoYaGuardadoSeRechazaSinGuardarLineas() {
        // La linea ya guardada vuelve en la lista (replay) y tambien esta en la base: contarla dos veces no cambia nada.
        ventaDelivery(Collections.singletonList(guardada("EFECTIVO", false)));
        assertEquals(MEZCLA, mensaje(() -> saveVentaDelivery(Arrays.asList(linea(1L, false), linea(3L, false)), new VentaCreditoInput())));
        verifyNoInteractions(cobroDetalleGraphQL);
    }

    @Test
    void deliveryConDescuentoGuardadoSeRechazaAunqueNoVuelvaEnLaLista() {
        ventaDelivery(Collections.singletonList(guardada("EFECTIVO", true)));
        assertEquals(DESCUENTO, mensaje(() -> saveVentaDelivery(Collections.singletonList(linea(3L, false)), new VentaCreditoInput())));
        verifyNoInteractions(cobroDetalleGraphQL);
    }

    @Test
    void deliverySinConvenioNoValida() {
        ventaDelivery(Collections.singletonList(guardada("EFECTIVO", true)));
        // Sin credito sigue de largo hasta guardar las lineas (aca falla mas adelante por los mocks, no por la regla).
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> saveVentaDelivery(Collections.singletonList(linea(1L, false)), null));
        assertNotEquals(MEZCLA, e.getMessage());
        assertNotEquals(DESCUENTO, e.getMessage());
    }

    @Test
    void deliveryConDescuentoGuardadoDelClienteDentroDelTopePasaLaRegla() {
        // El descuento ya guardado vuelve en la lista (replay, mismo id): no cuenta dos veces.
        CobroDetalle desc = guardada("EFECTIVO", true);
        desc.setId(70L);
        desc.setValor(10000d);
        desc.setCambio(1d);
        ventaDelivery(Collections.singletonList(desc));
        CobroDetalleInput replay = linea(1L, true, 10000);
        replay.setId(70L);
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> saveVentaDelivery(Arrays.asList(replay, linea(3L, false, 90000)), creditoDe(5L)));
        // Sigue de largo hasta guardar las lineas (falla mas adelante por los mocks, no por la regla).
        assertNotEquals(MEZCLA, e.getMessage());
        assertNotEquals(DESCUENTO, e.getMessage());
        assertNotEquals("El descuento supera el tope de 10%.", e.getMessage());
    }
}
