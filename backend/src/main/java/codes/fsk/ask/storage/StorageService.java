package codes.fsk.ask.storage;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

public interface StorageService {

    String type();

    void upload(String key, byte[] content, String contentType);

    StoredObject download(String key);

    void delete(String key);

    void copy(String sourceKey, String targetKey);

    ObjectMetadata metadata(String key);

    record StoredObject(InputStream content, long contentLength, String contentType, String etag)
            implements AutoCloseable {
        @Override
        public void close() throws IOException {
            if (content != null) {
                content.close();
            }
        }
    }

    record ObjectMetadata(long contentLength, String contentType, String etag, Instant lastModified) {}
}
