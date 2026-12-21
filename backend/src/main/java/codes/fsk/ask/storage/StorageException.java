package codes.fsk.ask.storage;

public class StorageException extends RuntimeException {

    private final boolean notFound;

    public StorageException(String message, boolean notFound, Throwable cause) {
        super(message, cause);
        this.notFound = notFound;
    }

    public boolean isNotFound() {
        return notFound;
    }
}
