package jterm.files;

/** Receives the progress of a transfer; called on the transfer's thread. */
public interface TransferProgress {

    TransferProgress NONE = new TransferProgress() {
        @Override
        public void file(String name, long size) {
        }

        @Override
        public boolean bytes(long count) {
            return true;
        }
    };

    /** A file starts; size -1 when unknown. */
    void file(String name, long size);

    /** More bytes were copied. @return false to cancel the transfer */
    boolean bytes(long count);
}
