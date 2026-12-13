package dev.daymark.watch;

record Model(String name, String fileName, long bytes, String sha256, String url) {
    static final Model STARTER = new Model(
            "SmolLM2 135M", "SmolLM2-135M-Instruct-Q4_K_M.gguf", 105454432L,
            "2e8040ceae7815abe0dcb3540b9995eaa1fa0d2ca9e797d0a635ae4433c68c2d", null);

    static final Model LARGER = new Model(
            "SmolLM2 360M", "SmolLM2-360M-Instruct-Q4_K_M.gguf", 270590880L,
            "2fa3f013dcdd7b99f9b237717fa0b12d75bbb89984cc1274be1471a465bac9c2",
            "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/"
                    + "7be6f65f1db715fe5dc5a4634c0d459b4eed42ec/SmolLM2-360M-Instruct-Q4_K_M.gguf");

    boolean bundled() {
        return url == null;
    }
}
