package com.douai.module.feature;

import android.content.ContentResolver;
import android.net.Uri;
import android.provider.DocumentsContract;

/** Writes only inside a tree the user granted to the host through the system picker. */
final class DownloadDocumentTree {
    private DownloadDocumentTree() { }

    static Uri root(String tree) throws java.io.IOException {
        try {
            Uri uri = Uri.parse(tree);
            if (!"content".equals(uri.getScheme()) || uri.getAuthority() == null
                    || !DocumentsContract.isTreeUri(uri)) throw new IllegalArgumentException();
            return DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri));
        } catch (RuntimeException failure) {
            throw DownloadFailure.DIRECTORY.error();
        }
    }

    static Uri create(ContentResolver resolver, Uri parent, String mime, String name) throws Exception {
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\")) {
            throw new IllegalArgumentException("文件名无效");
        }
        Uri document = DocumentsContract.createDocument(resolver, parent, mime, name);
        if (document == null) throw DownloadFailure.DIRECTORY.error();
        return document;
    }

    static boolean delete(ContentResolver resolver, Uri target) {
        if (target == null) return true;
        try { return DocumentsContract.deleteDocument(resolver, target); }
        catch (Exception ignored) { return false; }
    }
}
