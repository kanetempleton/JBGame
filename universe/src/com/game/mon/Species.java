package com.game.mon;

/**
 * The kinds of ByteMon. Every ByteMon is a piece of computer hardware or
 * software, and its moves are what that thing does: a calculator adds, a
 * floppy disk saves and loads, sudo deletes everything.
 *
 * <p>What each move does is in {@link Fighter#use}. Health, how often each
 * kind turns up in the wild and how well the wild ones fight were tuned by
 * simulating thousands of battles (see the README).</p>
 */
public enum Species {

    BITCHU("bitchu", "BitChu", 16, 0, 0, "Starter", "A pocket calculator. Every player has one, and it can never be lost.",
            new Move[]{m("ADD", "+1 health each", 0), m("SUBTRACT", "-1 enemy health each", 0), m("MULTIPLY", "Double the BitChus", 0),
                    m("DIVIDE", "Halve both healths", 0), m("CLEAR", "Back to one BitChu", 0)},
            new String[]{"ERROR 404: MERCY NOT FOUND.", "Please. I can count to 8 but not to 0.", "Don't divide me by zero."}),

    FLOPPIT("floppit", "Floppit", 16, 18, 40, "Common", "A 3.5 inch floppy disk. Hits hard from the start, and undoes damage by loading its save.",
            new Move[]{m("SAVE", "Remember its health", 0), m("LOAD", "Back to the saved health", 0), m("WRITE", "-5 enemy health", 0),
                    m("CORRUPT", "Enemy's next move misfires", 1)},
            new String[]{"W-wait! Stop! I give up!", "Please. I'm only 1.44 megabytes. I never hurt anybody.",
                    "I have three files on me. They're baby pictures. PLEASE.", "Abort, Retry, Fail? ...please pick Abort.",
                    "I'll hold your saves forever. Not one bad sector. I promise.", "Don't format me. I don't want to be blank.",
                    "Just press CATCH. Please. I'm begging you."}),

    WINDOWS("windows", "Windows OS", 20, 22, 15, "Common",
            "The worst ByteMon. Anything you do to it gives it a virus, and every virus makes it hurt itself or do something stupid.",
            new Move[]{m("UPDATE", "25% closer to updated", 0), m("DEFENDER", "Remove a virus. Maybe", 0), m("POP-UP", "-1 enemy health", 0),
                    m("BLUE SCREEN", "-3 to both of them", 0)},
            new String[]{"Windows OS has stopped working. Please don't make it worse.",
                    "Your ByteMon ran into a problem and needs to restart. Please.",
                    "Please wait while we reinstall your dignity... 0%",
                    "Have you tried turning me off and on again? Try that. Instead of this.",
                    "I'll stop the updates. I promise. Just CATCH me.",
                    "Would you like to send an error report? It just says: please don't."}),

    CURSORY("cursory", "Cursory", 14, 14, 40, "Common", "A computer mouse. Clicks fast, and drags the enemy's build-up into the Recycle Bin.",
            new Move[]{m("CLICK", "-3 enemy health", 0), m("DOUBLE CLICK", "-2 twice. Usually", 0), m("DRAG & DROP", "Bin the enemy's build-up", 0),
                    m("SCROLL AWAY", "Dodge the next attack", 2)},
            new String[]{"Click CATCH. It's right there. Please.", "I'll hover over anything you want. Please.",
                    "My cable's all tangled... I can't run...", "Squeak? Squeak. (That means please.)", "Don't drag me to the Recycle Bin!"}),

    QWERTY("qwerty", "Qwerty", 18, 14, 40, "Common", "A keyboard key. The faster it types, the harder it hits, and it can undo.",
            new Move[]{m("CLACK", "-2, +1 more each in a row", 0), m("CAPS LOCK", "Next attack does double", 2), m("CTRL+Z", "Undo the last hit", 2),
                    m("ALT+F4", "Enemy loses its next turn", 3)},
            new String[]{"PLEASE STOP. Sorry, caps lock was on. please stop.", "Ctrl+Z! Ctrl+Z! Undo! UNDO!",
                    "I'll type anything you want! A cover letter! Your thesis!", "asdfghjkl;  ...that's me crying.",
                    "My F key is broken. Press F to pay respects. Please."}),

    USBEE("usbee", "USBee", 16, 9, 85, "Uncommon", "A flash drive. It never plugs in the right way up until the third try, but when it does, it stings.",
            new Move[]{m("PLUG IN", "-8, on the third try", 0), m("AUTORUN", "Enemy -2 a turn, 3 turns", 3), m("TRANSFER", "-2 enemy, +2 self", 0),
                    m("EJECT", "Dodge the next attack", 2)},
            new String[]{"Please safely remove me first! You can't just yank me out!", "I'm only 8 gigabytes! It's mostly vacation photos!",
                    "Bzz... bzz... please don't format me.", "I'll go in the right way up first try. Forever. I swear.",
                    "Eject me. Please. That's all I ask."}),

    WIFIDO("wifido", "WiFido", 16, 9, 70, "Uncommon", "A wireless router with a dog's face. Hits harder with more bars, and its signal keeps dropping.",
            new Move[]{m("PING", "-1/3/5/7 by bars", 0), m("BOOST", "+1 bar", 0), m("BUFFER", "+4 health", 1), m("JAM", "Enemy's next hit is halved", 0)},
            new String[]{"My signal's at one bar... please...", "Connection lost. Reconnecting... reconnecting... please...",
                    "I'll give you the password! It's on the sticker on the bottom!", "No Internet. No hope. Just catch me.",
                    "Woof? ...that's 'please' in packets."}),

    PRINTERGEIST("printergeist", "Printergeist", 20, 9, 70, "Uncommon", "A haunted office printer. Hits hard, jams often, and nobody knows what PC LOAD LETTER means.",
            new Move[]{m("PRINT", "-6, unless it jams", 0), m("PC LOAD LETTER", "Enemy does a random move", 2), m("INK BLOT", "Enemy's next hit is halved", 0),
                    m("REFILL", "+4 health", 1)},
            new String[]{"PC LOAD... MERCY.", "Paper jam in tray 2. And in my heart. Please.", "I'll print your boarding pass! First try! Please!",
                    "Low on ink. Low on hope. Just catch me.", "I've haunted offices for decades. Don't make me haunt this one."}),

    TROJAN("trojan", "Trojan Horse", 18, 5, 60, "Rare", "A wooden horse that looks like a gift. Its gift goes off two turns later.",
            new Move[]{m("GIFT", "+2 enemy. Then -6", 3), m("BACKDOOR", "-2 enemy, +2 self", 0), m("KICK", "-4 enemy health", 1),
                    m("DISGUISE", "Dodge the next attack", 3)},
            new String[]{"Look, a free gift! It's... it's me. Take me. Please.", "I'm just a harmless horse. Totally empty inside.",
                    "There's nobody hiding in here, I swear. Don't knock.", "Accept my gift and let me live. No strings attached. Probably.",
                    "Beware of horses bearing gifts... no, trust me this time."}),

    BLOCKCHAIN("blockchain", "Blockchain", 26, 5, 90, "Rare", "A chain of blocks. Every block it mines makes its attack bigger and takes 1 off every hit on it (up to 3). Wild ones have been mining a while.",
            new Move[]{m("MINE", "+1 block, -1 health", 0), m("51% ATTACK", "-3 per block, spends half", 0), m("GAS FEE", "Enemy -2 a turn, 3 turns", 3),
                    m("LEDGER", "+1 health per block", 1)},
            new String[]{"Wait! This plea is permanently recorded on the ledger!", "I'll give you 10,000 coins! They're worth... something. Probably.",
                    "You can't delete me, I'm decentralized! ...Mostly. Please.", "Have fun staying poor. NO wait, I didn't mean that. Please.",
                    "Consensus has been reached: I surrender."}),

    RECURSAUR("recursaur", "Recursaur", 22, 5, 90, "Rare", "A recursive dinosaur. Each RECURSE hits twice as hard as the last, until the stack overflows.",
            new Move[]{m("RECURSE", "-2, -4, -8, then overflow", 0), m("BASE CASE", "+2 health per level", 0), m("INFINITE LOOP", "Enemy repeats its last move", 2),
                    m("CONSOLE.LOG", "-1 enemy health", 0)},
            new String[]{"Please stop. Please stop. Please stop. Please stop. Ple-", "I've reached my base case. Please return.",
                    "To understand mercy, you must first understand mercy. Please.", "Maximum recursion depth exceeded... in begging.",
                    "Stack trace: me, me, me, me, you hitting me."}),

    SUDO("sudo", "sudo", 32, 0, 20, "Legendary", "Root access. Ignores every status effect and every dodge. Every third turn it has to type its password. Only one is ever loose on the island.",
            new Move[]{m("RM -RF", "-9 enemy health", 1), m("KILL -9", "Ends an enemy at 10 or less", 0), m("CHMOD 000", "Enemy loses its next turn", 2),
                    m("ROOT", "+8 health, clears malware", 2)},
            new String[]{"[sudo] password for mercy:", "This incident will be reported.", "You are not in the sudoers file. Neither am I, apparently.",
                    "I never deny anything. Please don't deny me.", "I had root. I had everything. Just press CATCH.",
                    "sudo !! ...it's the same plea, with more authority."});

    /** A move: its name, a few words on what it does, and how many turns it needs after use before it can be used again. */
    public static final class Move {
        public final String name, info;
        public final int cooldown;

        Move(String name, String info, int cooldown) {
            this.name = name;
            this.info = info;
            this.cooldown = cooldown;
        }
    }

    private static Move m(String name, String info, int cooldown) {
        return new Move(name, info, cooldown);
    }

    public static final int MAX_COPIES = 8;     // 8 bits make a byte

    public final String id, title, rarity, about;
    public final int health;
    /** How often it turns up in the wild, relative to the others. 0: never (BitChu), or specially (sudo). */
    public final int weight;
    /** How well a wild one fights, out of 100: how often it makes the move a good player would. */
    public final int skill;
    public final Move[] moves;
    public final String[] pleas;

    Species(String id, String title, int health, int weight, int skill, String rarity, String about, Move[] moves, String[] pleas) {
        this.id = id;
        this.title = title;
        this.health = health;
        this.weight = weight;
        this.skill = skill;
        this.rarity = rarity;
        this.about = about;
        this.moves = moves;
        this.pleas = pleas;
    }

    public static Species of(String id) {
        for (Species s : values())
            if (s.id.equals(id))
                return s;
        return null;
    }
}
