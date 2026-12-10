package com.multivendor.marketplace.shared.kernel.error;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;

/** Recognises network failures anywhere in a cause chain. */
public final class ExceptionClassifier {

    private ExceptionClassifier() {
    }

    public static boolean isTimeout(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException
                    || (t instanceof HttpTimeoutException && !(t instanceof HttpConnectTimeoutException))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isConnectionFailure(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException
                    || t instanceof UnknownHostException || t instanceof UnresolvedAddressException) {
                return true;
            }
        }
        return false;
    }
}
