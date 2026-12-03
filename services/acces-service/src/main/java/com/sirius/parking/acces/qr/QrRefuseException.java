package com.sirius.parking.acces.qr;

/** Le QR présenté n'ouvre pas la borne ; le message est la raison du refus. */
public class QrRefuseException extends RuntimeException {

    public QrRefuseException(String raison) {
        super(raison);
    }
}
