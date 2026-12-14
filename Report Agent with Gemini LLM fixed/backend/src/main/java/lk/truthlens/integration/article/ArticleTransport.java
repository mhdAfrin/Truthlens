package lk.truthlens.integration.article;

import lk.truthlens.exception.ArticleImportException;

import java.io.IOException;

public interface ArticleTransport {
    record Page(int status, String location, String contentType, String encoding, byte[] body) {}

    Page get(ArticleDestinationPolicy.Target target, long remainingMillis) throws IOException;

    /** Same request with the headers an ordinary browser sends. Used only after the first request was turned away. */
    default Page getWithBrowserHeaders(ArticleDestinationPolicy.Target target, long remainingMillis) throws IOException {
        return get(target, remainingMillis);
    }

    default Page getEvidence(ArticleDestinationPolicy.Target target, long remainingMillis) throws IOException {
        return get(target, remainingMillis);
    }
}
