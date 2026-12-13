package com.franco.dev.service.sifen.service;

import com.franco.dev.domain.financiero.DocumentoElectronico;
import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.LoteDE;
import com.franco.dev.domain.financiero.enums.EstadoDE;
import com.franco.dev.service.financiero.DocumentoElectronicoService;
import com.franco.dev.service.financiero.LoteDEService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** El 0100 «Error inesperado» de SIFEN se reintenta solo dentro de las 72 h de firmado (#310). */
class SifenSchedulerServiceReintentoTest {

    private static final Long SUCURSAL_PROPIA = 24L;

    private DocumentoElectronicoService documentos;
    private SifenSchedulerService scheduler;

    @BeforeEach
    void setUp() {
        documentos = mock(DocumentoElectronicoService.class);
        scheduler = new SifenSchedulerService(mock(SifenService.class), documentos, mock(LoteDEService.class), SUCURSAL_PROPIA);
    }

    @Test
    void unPropioRecienteVuelveAPendienteSinLote() {
        DocumentoElectronico de = rechazado(1L, SUCURSAL_PROPIA, 5, 60);
        when(documentos.findRechazadosConCodigo(Collections.singletonList("0100"))).thenReturn(Collections.singletonList(de));

        scheduler.reintentarErroresTransitorios();

        assertEquals(EstadoDE.PENDIENTE, de.getEstado());
        assertNull(de.getLoteDe());
        verify(documentos).save(de);
    }

    @Test
    void noTocaLosViejosLosRecienRechazadosNiLosAjenos() {
        DocumentoElectronico viejo = rechazado(1L, SUCURSAL_PROPIA, 71, 60);
        DocumentoElectronico recienRechazado = rechazado(2L, SUCURSAL_PROPIA, 5, 10);
        DocumentoElectronico otraSucursal = rechazado(3L, 7L, 5, 60);
        when(documentos.findRechazadosConCodigo(any())).thenReturn(Arrays.asList(viejo, recienRechazado, otraSucursal));

        scheduler.reintentarErroresTransitorios();

        assertEquals(EstadoDE.RECHAZADO, viejo.getEstado());
        assertEquals(EstadoDE.RECHAZADO, recienRechazado.getEstado());
        assertEquals(EstadoDE.RECHAZADO, otraSucursal.getEstado());
        verify(documentos, never()).save(any());
    }

    @Test
    void sinFechaDeRespuestaSeReintenta() {
        DocumentoElectronico de = rechazado(1L, SUCURSAL_PROPIA, 5, 60);
        de.setFechaRecepcionSifen(null);
        when(documentos.findRechazadosConCodigo(any())).thenReturn(Collections.singletonList(de));

        scheduler.reintentarErroresTransitorios();

        assertEquals(EstadoDE.PENDIENTE, de.getEstado());
    }

    private static DocumentoElectronico rechazado(Long id, Long sucursalId, int horasDesdeCreado, int minutosDesdeRespuesta) {
        DocumentoElectronico de = new DocumentoElectronico();
        de.setId(id);
        de.setSucursalId(sucursalId);
        de.setCdc("CDC" + id);
        de.setEstado(EstadoDE.RECHAZADO);
        de.setCodigoRespuestaSifen("0100");
        de.setCreadoEn(LocalDateTime.now().minusHours(horasDesdeCreado));
        de.setFechaRecepcionSifen(LocalDateTime.now().minusMinutes(minutosDesdeRespuesta));
        de.setLoteDe(new LoteDE());
        FacturaLegal factura = new FacturaLegal();
        factura.setId(id + 1000);
        de.setFacturaLegal(factura);
        return de;
    }
}
