package dev.argos.agent.replay;

/**
 * Skin textures for the heads in the replay's hotbar: one series of letter blocks from minecraft-heads.com, in
 * colours that say what the button does, and a clock for the speed. The images lie on Mojang's texture server; a
 * head whose texture does not load shows a plain head, and its name still says what it does.
 */
final class ReplayIcons {

    private static final String BASE = "http://textures.minecraft.net/texture/";

    static final String SPEED = BASE + "5a45315ecf9ade8d6c479f3811f826f4254529b5b487faecfcb7ca3dea205dff";
    static final String REWIND = BASE + "c4e490e1658bfde4d4ef1ea7cd646c5353377905a1369b86ee966746ae25ca7";
    static final String PLAY = BASE + "6527ebae9f153154a7ed49c88c02b5a9a9ca7cb1618d9914a3d9df8ccb3c84";
    static final String PAUSE = BASE + "9e9e8a9e516956157fe442239585a67658b4337f4cc19d917faf954419f8170f";
    static final String FORWARD = BASE + "98f293f294980d732f523321c34a4cdcc3e6f9e36c9320e150f1cce31aa5";
    static final String MOMENT = BASE + "66245fb397b7c2b3a36e2a24d496be258f1cdf41054f99e9c65e1a673add7b4";
    static final String LEAVE = BASE + "beb588b21a6f98ad1ff4e085c552dcb050efc9cab427f46048f18fc803475f7";

    private ReplayIcons() {
    }
}
