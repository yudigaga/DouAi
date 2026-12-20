package com.douai.module.feature;

import android.system.ErrnoException;
import android.system.OsConstants;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeoutException;

enum DownloadFailure {
    NETWORK("网络连接失败，可重试", true),
    TIMEOUT("网络请求超时，可重试", true),
    INCOMPLETE("下载内容不完整，可重试", true),
    SOURCE("素材不可用，请回原作品重新选择", false),
    CHANGED("解析结果已变化，请回原作品重新选择", false),
    RESIDUE("未能确认本次输出已清理，请检查保存位置后重新下载", false),
    DIRECTORY("无法写入保存位置，请重新授权或选择目录", false),
    SPACE("存储空间不足，请清理后重试", false),
    UNKNOWN("下载失败，可查看调试日志", false);

    final String message;
    final boolean retryable;

    DownloadFailure(String message, boolean retryable) {
        this.message = message;
        this.retryable = retryable;
    }

    IOException error() {
        return new TransferException(this);
    }

    static IOException fromHttp(int status) {
        if (status == 401 || status == 403 || status == 404 || status == 410) return SOURCE.error();
        if (status == 408 || status == 504) return TIMEOUT.error();
        if (status == 429 || status >= 500) return NETWORK.error();
        return UNKNOWN.error();
    }

    static DownloadFailure classify(Exception error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof TransferException) return ((TransferException) cause).failure;
            if (cause instanceof SocketTimeoutException || cause instanceof TimeoutException) return TIMEOUT;
            if (cause instanceof UnknownHostException || cause instanceof ConnectException) return NETWORK;
            if (cause instanceof SecurityException) return DIRECTORY;
            if (cause instanceof ErrnoException) {
                int errno = ((ErrnoException) cause).errno;
                if (errno == OsConstants.ENOSPC) return SPACE;
                if (errno == OsConstants.EACCES || errno == OsConstants.EPERM) return DIRECTORY;
            }
        }
        return UNKNOWN;
    }

    private static final class TransferException extends IOException {
        final DownloadFailure failure;
        TransferException(DownloadFailure failure) {
            super(failure.name());
            this.failure = failure;
        }
    }
}
