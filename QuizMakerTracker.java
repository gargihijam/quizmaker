import javax.swing.*;
import javax.swing.border.*;
import javax.swing.event.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class QuizMakerTracker extends JFrame {

    // ========================= DATA MODELS =========================

    public static class Question implements Serializable {
        private static final long serialVersionUID = 1L;
        public String text;
        public String[] options;
        public int correctIndex;
        public String explanation;

        public Question(String text, String[] options, int correctIndex, String explanation) {
            this.text = text;
            this.options = Arrays.copyOf(options, 4);
            this.correctIndex = correctIndex;
            this.explanation = explanation == null ? "" : explanation;
        }
    }

    public static class Quiz implements Serializable {
        private static final long serialVersionUID = 1L;
        public String id;
        public String title;
        public String category;
        public int timeLimitSeconds; // 0 = untimed
        public boolean isCustom;
        public List<Question> questions;

        public Quiz(String id, String title, String category, int timeLimitSeconds, boolean isCustom, List<Question> questions) {
            this.id = id;
            this.title = title;
            this.category = category;
            this.timeLimitSeconds = timeLimitSeconds;
            this.isCustom = isCustom;
            this.questions = new ArrayList<>(questions);
        }
    }

    public static class AnswerRecord implements Serializable {
        private static final long serialVersionUID = 1L;
        public String questionText;
        public String selectedOption;
        public String correctOption;
        public boolean correct;
        public String explanation;

        public AnswerRecord(String questionText, String selectedOption, String correctOption, boolean correct, String explanation) {
            this.questionText = questionText;
            this.selectedOption = selectedOption;
            this.correctOption = correctOption;
            this.correct = correct;
            this.explanation = explanation;
        }
    }

    public static class QuizAttempt implements Serializable {
        private static final long serialVersionUID = 1L;
        public String quizId;
        public String quizTitle;
        public String category;
        public int score;
        public int total;
        public double percentage;
        public int durationSeconds;
        public String timestamp;
        public List<AnswerRecord> review;

        public QuizAttempt(String quizId, String quizTitle, String category, int score, int total,
                           int durationSeconds, String timestamp, List<AnswerRecord> review) {
            this.quizId = quizId;
            this.quizTitle = quizTitle;
            this.category = category;
            this.score = score;
            this.total = total;
            this.percentage = total == 0 ? 0.0 : (score * 100.0) / total;
            this.durationSeconds = durationSeconds;
            this.timestamp = timestamp;
            this.review = new ArrayList<>(review);
        }
    }

    public static class AppData implements Serializable {
        private static final long serialVersionUID = 1L;
        public List<Quiz> quizzes = new ArrayList<>();
        public List<QuizAttempt> attempts = new ArrayList<>();
        public boolean darkMode = true;
    }

    // ========================= THEME PALETTE =========================

    private static class Theme {
        Color bg, surface, card, border, text, muted, accent, accentText, inputBg;
        final Color success = new Color(34, 197, 94);
        final Color danger = new Color(239, 68, 68);
        final Color warning = new Color(245, 158, 11);

        Theme(boolean dark) {
            if (dark) {
                bg = new Color(8, 12, 20);
                surface = new Color(13, 19, 32);
                card = new Color(16, 25, 43);
                border = new Color(31, 43, 63);
                text = new Color(243, 244, 246);
                muted = new Color(148, 163, 184);
                accent = new Color(163, 230, 53);
                accentText = new Color(8, 12, 20);
                inputBg = new Color(13, 19, 32);
            } else {
                bg = new Color(243, 245, 249);
                surface = new Color(255, 255, 255);
                card = new Color(255, 255, 255);
                border = new Color(220, 226, 235);
                text = new Color(17, 24, 39);
                muted = new Color(100, 116, 139);
                accent = new Color(101, 163, 13);
                accentText = new Color(255, 255, 255);
                inputBg = new Color(248, 250, 252);
            }
        }
    }

    // ========================= APP STATE =========================

    private static final File DATA_FILE = new File(System.getProperty("user.home"), ".quiz_maker_tracker.dat");
    private AppData appData;
    private Theme theme;

    private JPanel rootPanel;
    private JPanel contentContainer;
    private String currentView = "DASHBOARD";

    // Runner state
    private Quiz activeQuiz;
    private int currentQuestionIdx;
    private int currentScore;
    private int elapsedSeconds;
    private boolean currentAnswered;
    private List<AnswerRecord> currentReview = new ArrayList<>();
    private Timer quizTimer;
    private QuizAttempt lastAttempt;

    // Maker state
    private Quiz editingQuiz;

    // ========================= CONSTRUCTOR =========================

    public QuizMakerTracker() {
        super("Quiz Maker & Tracker");
        this.appData = loadData();
        this.theme = new Theme(appData.darkMode);

        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1100, 820);
        setMinimumSize(new Dimension(800, 640));
        setLocationRelativeTo(null);

        rootPanel = new JPanel(new BorderLayout());
        setContentPane(rootPanel);

        rebuildUI();
    }

    // ========================= PERSISTENCE & STARTER DATA =========================

    private AppData loadData() {
        if (DATA_FILE.exists()) {
            try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(DATA_FILE))) {
                Object obj = ois.readObject();
                if (obj instanceof AppData) {
                    AppData loaded = (AppData) obj;
                    if (loaded.quizzes == null) loaded.quizzes = new ArrayList<>();
                    if (loaded.attempts == null) loaded.attempts = new ArrayList<>();
                    if (loaded.quizzes.isEmpty()) loaded.quizzes.addAll(createStarterQuizzes());
                    return loaded;
                }
            } catch (Exception ignored) {
            }
        }
        AppData fresh = new AppData();
        fresh.quizzes.addAll(createStarterQuizzes());
        return fresh;
    }

    private void saveData() {
        try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(DATA_FILE))) {
            oos.writeObject(appData);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not save data: " + ex.getMessage(),
                    "Storage Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private List<Quiz> createStarterQuizzes() {
        List<Quiz> list = new ArrayList<>();

        list.add(new Quiz("starter-java", "Java & Android Basics", "Java & Android", 180, false, Arrays.asList(
                new Question("Which method is the entry point of a standard Java application?",
                        new String[]{"start(String[] args)", "public static void main(String[] args)", "init()", "run(String[] args)"},
                        1, "The JVM looks for 'public static void main(String[] args)' to begin program execution."),
                new Question("In Android, which file declares activities, permissions, and app metadata?",
                        new String[]{"build.gradle", "strings.xml", "AndroidManifest.xml", "MainActivity.java"},
                        2, "AndroidManifest.xml provides essential information about your app to the Android OS."),
                new Question("Which keyword prevents a Java class from being subclassed?",
                        new String[]{"static", "private", "abstract", "final"},
                        3, "Marking a class as 'final' prevents other classes from extending it."),
                new Question("What is used in Android to navigate from one Activity to another?",
                        new String[]{"Intent", "Bundle", "Adapter", "FragmentManager"},
                        0, "An explicit Intent specifies the target Activity class to start via startActivity()."),
                new Question("Which collection class guarantees unique elements with O(1) average lookup?",
                        new String[]{"ArrayList", "LinkedList", "HashSet", "Vector"},
                        2, "HashSet uses a hash table internally to ensure uniqueness and constant-time average lookup.")
        )));

        list.add(new Quiz("starter-web", "Web Development Fundamentals", "Web Dev", 180, false, Arrays.asList(
                new Question("Which HTML element represents the main self-contained content of a document?",
                        new String[]{"<section>", "<main>", "<header>", "<div>"},
                        1, "The <main> element identifies the dominant content of the <body> for accessibility and semantics."),
                new Question("In CSS Flexbox, which property aligns items along the cross axis?",
                        new String[]{"justify-content", "flex-direction", "align-items", "flex-wrap"},
                        2, "justify-content controls the main axis, whereas align-items aligns items along the cross axis."),
                new Question("Which HTTP status code indicates a resource was successfully created?",
                        new String[]{"200 OK", "201 Created", "204 No Content", "301 Moved Permanently"},
                        1, "HTTP 201 Created indicates that the request succeeded and led to the creation of a new resource."),
                new Question("What does 'localStorage' store in the browser?",
                        new String[]{"Binary files only", "Key-value string pairs", "SQL tables", "Encrypted cookies"},
                        1, "Web localStorage persists string key-value pairs across browser sessions."),
                new Question("Which JavaScript array method creates a new array by transforming every element?",
                        new String[]{"forEach()", "filter()", "map()", "reduce()"},
                        2, "map() applies a callback to each element and returns a new array of the same length.")
        )));

        list.add(new Quiz("starter-ai", "AI & Python Quick Quiz", "AI & Python", 180, false, Arrays.asList(
                new Question("Which Python library is primarily used for tabular data manipulation with DataFrames?",
                        new String[]{"Matplotlib", "Pandas", "Requests", "Tkinter"},
                        1, "Pandas provides DataFrame and Series data structures for structured data analysis."),
                new Question("What happens when a machine learning model memorizes training data and fails to generalize?",
                        new String[]{"Underfitting", "Regularization", "Overfitting", "Cross-validation"},
                        2, "Overfitting occurs when a model captures noise in the training set, hurting test accuracy."),
                new Question("Which data type in Python is immutable?",
                        new String[]{"list", "dict", "set", "tuple"},
                        3, "Tuples cannot be modified after creation, unlike lists, dictionaries, and sets."),
                new Question("In supervised learning, what is the goal of classification?",
                        new String[]{"Predict a discrete category label", "Cluster unlabeled points", "Reduce dimensions", "Predict a continuous price"},
                        0, "Classification assigns inputs into discrete classes, while regression predicts continuous values."),
                new Question("Which metric balances Precision and Recall into a single harmonic mean?",
                        new String[]{"R-squared", "MSE", "F1-Score", "Silhouette Score"},
                        2, "F1-Score is 2 * (Precision * Recall) / (Precision + Recall), ideal for imbalanced classes.")
        )));

        return list;
    }

    // ========================= NAVIGATION & SHELL =========================

    private void stopTimer() {
        if (quizTimer != null && quizTimer.isRunning()) {
            quizTimer.stop();
        }
    }

    private void navigateTo(String view) {
        if (!"RUNNER".equals(view)) {
            stopTimer();
        }
        currentView = view;
        rebuildUI();
    }

    private void rebuildUI() {
        theme = new Theme(appData.darkMode);
        rootPanel.removeAll();
        rootPanel.setBackground(theme.bg);

        rootPanel.add(buildNavbar(), BorderLayout.NORTH);

        contentContainer = new JPanel(new BorderLayout());
        contentContainer.setBackground(theme.bg);

        switch (currentView) {
            case "DASHBOARD":
                contentContainer.add(buildDashboardView(), BorderLayout.CENTER);
                break;
            case "RUNNER":
                contentContainer.add(buildRunnerView(), BorderLayout.CENTER);
                break;
            case "RESULTS":
                contentContainer.add(buildResultsView(), BorderLayout.CENTER);
                break;
            case "MAKER":
                contentContainer.add(buildMakerView(), BorderLayout.CENTER);
                break;
            case "TRACKER":
                contentContainer.add(buildTrackerView(), BorderLayout.CENTER);
                break;
            default:
                contentContainer.add(buildDashboardView(), BorderLayout.CENTER);
        }

        rootPanel.add(contentContainer, BorderLayout.CENTER);
        rootPanel.add(buildBottomNavigation(), BorderLayout.SOUTH);
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    private JPanel buildNavbar() {
        JPanel nav = new JPanel(new BorderLayout());
        nav.setBackground(theme.surface);
        nav.setBorder(new CompoundBorder(
                new MatteBorder(0, 0, 1, 0, theme.border),
                new EmptyBorder(12, 24, 12, 24)
        ));

        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        brand.setOpaque(false);
        JLabel mark = new JLabel("✓", SwingConstants.CENTER);
        mark.setOpaque(true);
        mark.setBackground(theme.accent);
        mark.setForeground(theme.accentText);
        mark.setFont(new Font("SansSerif", Font.BOLD, 18));
        mark.setPreferredSize(new Dimension(38, 38));
        mark.setBorder(new LineBorder(theme.accent, 1, true));

        JLabel title = new JLabel("Quiz Maker");
        title.setFont(new Font("SansSerif", Font.BOLD, 18));
        title.setForeground(theme.text);
        brand.add(mark);
        brand.add(title);
        nav.add(brand, BorderLayout.WEST);

        JButton themeBtn = createSecondaryButton(appData.darkMode ? "☾" : "☀");
        themeBtn.setToolTipText(appData.darkMode ? "Switch to light mode" : "Switch to dark mode");
        themeBtn.setFont(new Font("SansSerif", Font.BOLD, 18));
        themeBtn.setPreferredSize(new Dimension(44, 40));
        themeBtn.addActionListener(e -> {
            appData.darkMode = !appData.darkMode;
            saveData();
            rebuildUI();
        });
        nav.add(themeBtn, BorderLayout.EAST);

        return nav;
    }

    private JPanel buildBottomNavigation() {
        JPanel nav = new JPanel(new GridLayout(1, 3));
        nav.setBackground(theme.surface);
        nav.setBorder(new CompoundBorder(
                new MatteBorder(1, 0, 0, 0, theme.border),
                new EmptyBorder(8, 24, 8, 24)
        ));

        JButton dashboard = createBottomNavButton("⌂", "Dashboard",
                "DASHBOARD".equals(currentView));
        dashboard.addActionListener(e -> navigateTo("DASHBOARD"));

        JButton create = createBottomNavButton("+", "Create",
                "MAKER".equals(currentView));
        create.addActionListener(e -> {
            editingQuiz = null;
            navigateTo("MAKER");
        });

        JButton tracker = createBottomNavButton("▥", "Tracker",
                "TRACKER".equals(currentView));
        tracker.addActionListener(e -> navigateTo("TRACKER"));

        nav.add(dashboard);
        nav.add(create);
        nav.add(tracker);
        return nav;
    }

    // ========================= VIEW 1: DASHBOARD =========================

    private JComponent buildDashboardView() {
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setBackground(theme.bg);
        page.setBorder(new EmptyBorder(20, 28, 28, 28));

        int quizzesTaken = appData.attempts.size();
        double avgScore = appData.attempts.stream().mapToDouble(a -> a.percentage).average().orElse(0.0);
        double bestScore = appData.attempts.stream().mapToDouble(a -> a.percentage).max().orElse(0.0);
        long customCount = appData.quizzes.stream().filter(q -> q.isCustom).count();

        JPanel intro = new JPanel(new BorderLayout(16, 0));
        intro.setOpaque(false);
        intro.setBorder(new EmptyBorder(0, 0, 22, 0));
        JPanel introText = new JPanel();
        introText.setLayout(new BoxLayout(introText, BoxLayout.Y_AXIS));
        introText.setOpaque(false);
        JLabel heading = new JLabel("Dashboard");
        heading.setForeground(theme.text);
        heading.setFont(new Font("SansSerif", Font.BOLD, 34));
        JLabel subtitle = new JLabel("<html>Select a quiz to practice, or build your own custom<br>assessment.</html>");
        subtitle.setForeground(theme.muted);
        subtitle.setFont(new Font("SansSerif", Font.PLAIN, 16));
        introText.add(heading);
        introText.add(Box.createVerticalStrut(4));
        introText.add(subtitle);

        JPanel introActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        introActions.setOpaque(false);
        JButton importExportBtn = createSecondaryButton("↔  Import / Export");
        importExportBtn.addActionListener(e -> {
            editingQuiz = null;
            navigateTo("MAKER");
        });
        JButton newQuizBtn = createPrimaryButton("+  Create Quiz");
        newQuizBtn.addActionListener(e -> {
            editingQuiz = null;
            navigateTo("MAKER");
        });
        introActions.add(importExportBtn);
        introActions.add(newQuizBtn);
        intro.add(introText, BorderLayout.CENTER);
        intro.add(introActions, BorderLayout.EAST);
        page.add(intro);

        JPanel kpiGrid = new JPanel(new GridLayout(2, 2, 18, 18));
        kpiGrid.setOpaque(false);
        kpiGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
        kpiGrid.add(createKpiCard("QUIZZES TAKEN", String.valueOf(quizzesTaken),
                "Total completed attempts", theme.accent, new Color(163, 230, 53), "▢"));
        kpiGrid.add(createKpiCard("AVERAGE SCORE", String.format("%.0f%%", avgScore),
                "Across all attempts", theme.text, new Color(56, 189, 248), "↗"));
        kpiGrid.add(createKpiCard("BEST SCORE", String.format("%.0f%%", bestScore),
                "Highest accuracy achieved", theme.text, theme.warning, "✧"));
        kpiGrid.add(createKpiCard("CUSTOM QUIZZES", String.valueOf(customCount),
                "Created by you", theme.text, new Color(192, 132, 252), "↗"));
        page.add(kpiGrid);
        page.add(Box.createVerticalStrut(24));

        JPanel quizSection = new JPanel(new BorderLayout(0, 14));
        quizSection.setOpaque(false);
        quizSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel quizzesHeading = new JLabel("Choose a Quiz");
        quizzesHeading.setForeground(theme.text);
        quizzesHeading.setFont(new Font("SansSerif", Font.BOLD, 20));
        quizSection.add(quizzesHeading, BorderLayout.NORTH);

        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        filters.setOpaque(false);
        JTextField searchField = createStyledTextField("", 22);
        searchField.setToolTipText("Search quizzes by title or category...");
        JLabel searchLbl = new JLabel("Search:");
        searchLbl.setForeground(theme.muted);
        searchLbl.setFont(new Font("SansSerif", Font.BOLD, 13));

        Set<String> categories = new LinkedHashSet<>();
        categories.add("All Categories");
        for (Quiz q : appData.quizzes) categories.add(q.category);

        JComboBox<String> catBox = createStyledComboBox(categories.toArray(new String[0]));

        filters.add(searchLbl);
        filters.add(searchField);
        filters.add(catBox);
        quizSection.add(filters, BorderLayout.CENTER);

        // Quizzes Grid Container
        JPanel listHolder = new JPanel();
        listHolder.setLayout(new BoxLayout(listHolder, BoxLayout.Y_AXIS));
        listHolder.setBackground(theme.bg);

        Runnable refreshCards = () -> {
            listHolder.removeAll();
            String query = searchField.getText().trim().toLowerCase();
            String selectedCat = (String) catBox.getSelectedItem();

            JPanel grid = new JPanel(new GridLayout(0, 2, 18, 18));
            grid.setBackground(theme.bg);

            int shown = 0;
            for (Quiz q : appData.quizzes) {
                boolean matchCat = "All Categories".equals(selectedCat) || q.category.equalsIgnoreCase(selectedCat);
                boolean matchSearch = query.isEmpty()
                        || q.title.toLowerCase().contains(query)
                        || q.category.toLowerCase().contains(query);
                if (matchCat && matchSearch) {
                    grid.add(createQuizCard(q));
                    shown++;
                }
            }

            if (shown == 0) {
                JLabel empty = new JLabel("No quizzes match your filter. Use Create Quiz to build one.");
                empty.setForeground(theme.muted);
                empty.setFont(new Font("SansSerif", Font.PLAIN, 15));
                empty.setBorder(new EmptyBorder(40, 10, 40, 10));
                listHolder.add(empty);
            } else {
                JPanel wrapper = new JPanel(new BorderLayout());
                wrapper.setBackground(theme.bg);
                wrapper.add(grid, BorderLayout.NORTH);
                listHolder.add(wrapper);
            }

            listHolder.revalidate();
            listHolder.repaint();
        };

        searchField.getDocument().addDocumentListener(new SimpleDocListener(refreshCards));
        catBox.addActionListener(e -> refreshCards.run());
        refreshCards.run();

        quizSection.add(listHolder, BorderLayout.SOUTH);
        page.add(quizSection);
        return createStyledScrollPane(page);
    }

    private JPanel createKpiCard(String label, String value, String subtitle,
                                 Color valueColor, Color iconColor, String icon) {
        JPanel card = createCardPanel(new BorderLayout(0, 10));
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JLabel lbl = new JLabel(label);
        lbl.setForeground(theme.muted);
        lbl.setFont(new Font("SansSerif", Font.BOLD, 13));
        JLabel iconLabel = new JLabel(icon, SwingConstants.CENTER);
        iconLabel.setOpaque(true);
        iconLabel.setBackground(new Color(iconColor.getRed(), iconColor.getGreen(), iconColor.getBlue(), 28));
        iconLabel.setForeground(iconColor);
        iconLabel.setFont(new Font("SansSerif", Font.BOLD, 19));
        iconLabel.setPreferredSize(new Dimension(40, 40));
        iconLabel.setBorder(new LineBorder(new Color(iconColor.getRed(), iconColor.getGreen(), iconColor.getBlue(), 35), 1, true));
        header.add(lbl, BorderLayout.WEST);
        header.add(iconLabel, BorderLayout.EAST);

        JPanel details = new JPanel();
        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.setOpaque(false);
        JLabel val = new JLabel(value);
        val.setForeground(valueColor);
        val.setFont(new Font("SansSerif", Font.BOLD, 38));
        JLabel description = new JLabel(subtitle);
        description.setForeground(theme.muted);
        description.setFont(new Font("SansSerif", Font.PLAIN, 14));
        details.add(val);
        details.add(Box.createVerticalStrut(2));
        details.add(description);

        card.add(header, BorderLayout.NORTH);
        card.add(details, BorderLayout.CENTER);
        card.setPreferredSize(new Dimension(220, 166));
        return card;
    }

    private JPanel createQuizCard(Quiz q) {
        JPanel card = createCardPanel(new BorderLayout(0, 12));

        // Header with category badge
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);

        JLabel title = new JLabel("<html><b>" + escapeHtml(q.title) + "</b></html>");
        title.setForeground(theme.text);
        title.setFont(new Font("SansSerif", Font.BOLD, 16));

        JLabel badge = new JLabel(q.category);
        badge.setOpaque(true);
        badge.setBackground(theme.bg);
        badge.setForeground(theme.accent);
        badge.setFont(new Font("SansSerif", Font.BOLD, 11));
        badge.setBorder(new CompoundBorder(new LineBorder(theme.border, 1, true), new EmptyBorder(3, 8, 3, 8)));

        header.add(title, BorderLayout.CENTER);
        header.add(badge, BorderLayout.EAST);

        // Metadata
        double bestForQuiz = appData.attempts.stream()
                .filter(a -> a.quizId.equals(q.id))
                .mapToDouble(a -> a.percentage)
                .max().orElse(-1.0);
        String timeInfo = q.timeLimitSeconds > 0 ? formatTime(q.timeLimitSeconds) + " limit" : "Untimed";
        String bestInfo = bestForQuiz >= 0 ? String.format("  |  Best: %.0f%%", bestForQuiz) : "";

        JLabel meta = new JLabel(q.questions.size() + " Questions  |  " + timeInfo + bestInfo);
        meta.setForeground(theme.muted);
        meta.setFont(new Font("SansSerif", Font.PLAIN, 13));

        // Action buttons
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);

        JButton startBtn = createPrimaryButton("Start Quiz");
        startBtn.addActionListener(e -> startQuiz(q));

        JButton editBtn = createSecondaryButton("Edit");
        editBtn.addActionListener(e -> {
            editingQuiz = q;
            navigateTo("MAKER");
        });

        JButton delBtn = createDangerButton("Delete");
        delBtn.addActionListener(e -> {
            int confirm = JOptionPane.showConfirmDialog(this,
                    "Delete quiz \"" + q.title + "\"?", "Confirm Delete", JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                appData.quizzes.remove(q);
                saveData();
                rebuildUI();
            }
        });

        actions.add(startBtn);
        actions.add(editBtn);
        actions.add(delBtn);

        card.add(header, BorderLayout.NORTH);
        card.add(meta, BorderLayout.CENTER);
        card.add(actions, BorderLayout.SOUTH);
        return card;
    }

    // ========================= VIEW 2: INTERACTIVE QUIZ RUNNER =========================

    private void startQuiz(Quiz q) {
        if (q.questions.isEmpty()) {
            JOptionPane.showMessageDialog(this, "This quiz has no questions yet.", "Empty Quiz", JOptionPane.WARNING_MESSAGE);
            return;
        }
        stopTimer();
        activeQuiz = q;
        currentQuestionIdx = 0;
        currentScore = 0;
        elapsedSeconds = 0;
        currentAnswered = false;
        currentReview = new ArrayList<>();
        navigateTo("RUNNER");
    }

    private JComponent buildRunnerView() {
        JPanel page = new JPanel(new BorderLayout(0, 18));
        page.setBackground(theme.bg);
        page.setBorder(new EmptyBorder(24, 36, 24, 36));

        // Top Bar
        JPanel topBar = createCardPanel(new BorderLayout(12, 10));
        JPanel statsRow = new JPanel(new BorderLayout());
        statsRow.setOpaque(false);

        JLabel titleLbl = new JLabel(activeQuiz.title);
        titleLbl.setForeground(theme.text);
        titleLbl.setFont(new Font("SansSerif", Font.BOLD, 17));

        JPanel rightStats = new JPanel(new FlowLayout(FlowLayout.RIGHT, 18, 0));
        rightStats.setOpaque(false);

        JLabel qCounterLbl = new JLabel();
        qCounterLbl.setForeground(theme.muted);
        qCounterLbl.setFont(new Font("SansSerif", Font.BOLD, 14));

        JLabel scoreLbl = new JLabel();
        scoreLbl.setForeground(theme.accent);
        scoreLbl.setFont(new Font("SansSerif", Font.BOLD, 14));

        JLabel timerLbl = new JLabel();
        timerLbl.setForeground(theme.warning);
        timerLbl.setFont(new Font("Monospaced", Font.BOLD, 15));

        JButton exitBtn = createSecondaryButton("Exit");
        exitBtn.addActionListener(e -> navigateTo("DASHBOARD"));

        rightStats.add(qCounterLbl);
        rightStats.add(scoreLbl);
        rightStats.add(timerLbl);
        rightStats.add(exitBtn);

        statsRow.add(titleLbl, BorderLayout.WEST);
        statsRow.add(rightStats, BorderLayout.EAST);

        JProgressBar progressBar = new JProgressBar(0, activeQuiz.questions.size());
        progressBar.setForeground(theme.accent);
        progressBar.setBackground(theme.bg);
        progressBar.setBorderPainted(false);
        progressBar.setPreferredSize(new Dimension(100, 8));

        topBar.add(statsRow, BorderLayout.NORTH);
        topBar.add(progressBar, BorderLayout.SOUTH);
        page.add(topBar, BorderLayout.NORTH);

        // Center Question & Options Card
        JPanel qCard = createCardPanel(new BorderLayout(0, 18));
        JLabel questionLbl = new JLabel();
        questionLbl.setForeground(theme.text);
        questionLbl.setFont(new Font("SansSerif", Font.BOLD, 19));

        JPanel optionsGrid = new JPanel(new GridLayout(4, 1, 0, 10));
        optionsGrid.setOpaque(false);
        JButton[] optionBtns = new JButton[4];

        for (int i = 0; i < 4; i++) {
            JButton btn = new JButton();
            btn.setHorizontalAlignment(SwingConstants.LEFT);
            btn.setFont(new Font("SansSerif", Font.PLAIN, 15));
            btn.setFocusPainted(false);
            btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            btn.setBorder(new CompoundBorder(new LineBorder(theme.border, 1, true), new EmptyBorder(14, 16, 14, 16)));
            optionBtns[i] = btn;
            optionsGrid.add(btn);
        }

        // Feedback Panel
        JPanel feedbackBox = new JPanel(new BorderLayout());
        feedbackBox.setOpaque(true);
        feedbackBox.setBackground(theme.bg);
        feedbackBox.setBorder(new CompoundBorder(new LineBorder(theme.border, 1, true), new EmptyBorder(12, 16, 12, 16)));
        feedbackBox.setVisible(false);

        JLabel feedbackLbl = new JLabel();
        feedbackLbl.setFont(new Font("SansSerif", Font.PLAIN, 14));
        feedbackBox.add(feedbackLbl, BorderLayout.CENTER);

        JPanel centerBody = new JPanel(new BorderLayout(0, 16));
        centerBody.setOpaque(false);
        centerBody.add(questionLbl, BorderLayout.NORTH);
        centerBody.add(optionsGrid, BorderLayout.CENTER);
        centerBody.add(feedbackBox, BorderLayout.SOUTH);

        qCard.add(centerBody, BorderLayout.CENTER);
        page.add(qCard, BorderLayout.CENTER);

        // Bottom Controls
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);

        JLabel hintLbl = new JLabel("Shortcuts: Press 1-4 to answer, Enter for next");
        hintLbl.setForeground(theme.muted);
        hintLbl.setFont(new Font("SansSerif", Font.PLAIN, 12));

        JButton nextBtn = createPrimaryButton("Next Question ->");
        nextBtn.setEnabled(false);

        footer.add(hintLbl, BorderLayout.WEST);
        footer.add(nextBtn, BorderLayout.EAST);
        page.add(footer, BorderLayout.SOUTH);

        // Render Current Question Logic
        Runnable renderQuestion = () -> {
            Question q = activeQuiz.questions.get(currentQuestionIdx);
            currentAnswered = false;
            qCounterLbl.setText("Question " + (currentQuestionIdx + 1) + " / " + activeQuiz.questions.size());
            scoreLbl.setText("Score: " + currentScore);
            progressBar.setValue(currentQuestionIdx);
            questionLbl.setText("<html><body style='width:780px'>" + escapeHtml(q.text) + "</body></html>");
            feedbackBox.setVisible(false);
            nextBtn.setEnabled(false);
            nextBtn.setText(currentQuestionIdx == activeQuiz.questions.size() - 1 ? "Finish Quiz" : "Next Question ->");

            for (int i = 0; i < 4; i++) {
                optionBtns[i].setText("<html>[" + (i + 1) + "]  " + escapeHtml(q.options[i]) + "</html>");
                optionBtns[i].setBackground(theme.surface);
                optionBtns[i].setForeground(theme.text);
                optionBtns[i].setBorder(new CompoundBorder(new LineBorder(theme.border, 1, true), new EmptyBorder(14, 16, 14, 16)));
            }
        };

        java.util.function.IntConsumer handleAnswer = choice -> {
            if (currentAnswered) return;
            currentAnswered = true;
            Question q = activeQuiz.questions.get(currentQuestionIdx);
            boolean isCorrect = (choice == q.correctIndex);
            if (isCorrect) currentScore++;

            currentReview.add(new AnswerRecord(
                    q.text, q.options[choice], q.options[q.correctIndex], isCorrect, q.explanation
            ));

            for (int i = 0; i < 4; i++) {
                if (i == q.correctIndex) {
                    optionBtns[i].setBackground(theme.success);
                    optionBtns[i].setForeground(Color.WHITE);
                } else if (i == choice) {
                    optionBtns[i].setBackground(theme.danger);
                    optionBtns[i].setForeground(Color.WHITE);
                }
            }

            scoreLbl.setText("Score: " + currentScore);
            progressBar.setValue(currentQuestionIdx + 1);

            String statusText = isCorrect ? "Correct! " : "Incorrect. Correct answer: " + q.options[q.correctIndex] + ". ";
            String expText = q.explanation.isEmpty() ? "" : "<br/>" + escapeHtml(q.explanation);
            feedbackLbl.setForeground(isCorrect ? theme.success : theme.danger);
            feedbackLbl.setText("<html><body style='width:760px'><b>" + escapeHtml(statusText) + "</b>" +
                    "<span style='color:" + toHex(theme.text) + "'>" + expText + "</span></body></html>");
            feedbackBox.setVisible(true);
            nextBtn.setEnabled(true);
        };

        Runnable finishOrNext = () -> {
            if (!currentAnswered) return;
            if (currentQuestionIdx + 1 < activeQuiz.questions.size()) {
                currentQuestionIdx++;
                renderQuestion.run();
            } else {
                completeQuiz();
            }
        };

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            optionBtns[i].addActionListener(e -> handleAnswer.accept(idx));
        }
        nextBtn.addActionListener(e -> finishOrNext.run());

        // Keyboard shortcuts (1-4 and Enter)
        InputMap im = page.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = page.getActionMap();
        int[] keyCodes = {KeyEvent.VK_1, KeyEvent.VK_2, KeyEvent.VK_3, KeyEvent.VK_4};
        int[] numpadCodes = {KeyEvent.VK_NUMPAD1, KeyEvent.VK_NUMPAD2, KeyEvent.VK_NUMPAD3, KeyEvent.VK_NUMPAD4};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            String keyName = "opt_" + i;
            im.put(KeyStroke.getKeyStroke(keyCodes[i], 0), keyName);
            im.put(KeyStroke.getKeyStroke(numpadCodes[i], 0), keyName);
            am.put(keyName, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    handleAnswer.accept(idx);
                }
            });
        }
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "next_q");
        am.put("next_q", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                finishOrNext.run();
            }
        });

        // Timer
        Runnable updateTimerLabel = () -> {
            if (activeQuiz.timeLimitSeconds > 0) {
                int remaining = Math.max(0, activeQuiz.timeLimitSeconds - elapsedSeconds);
                timerLbl.setText("Time Left: " + formatTime(remaining));
                if (remaining <= 15) timerLbl.setForeground(theme.danger);
            } else {
                timerLbl.setText("Elapsed: " + formatTime(elapsedSeconds));
            }
        };
        updateTimerLabel.run();

        quizTimer = new Timer(1000, e -> {
            elapsedSeconds++;
            updateTimerLabel.run();
            if (activeQuiz.timeLimitSeconds > 0 && elapsedSeconds >= activeQuiz.timeLimitSeconds) {
                stopTimer();
                JOptionPane.showMessageDialog(this, "Time's up! Submitting your quiz.", "Time Expired", JOptionPane.INFORMATION_MESSAGE);
                completeQuiz();
            }
        });
        quizTimer.start();

        renderQuestion.run();
        return page;
    }

    private void completeQuiz() {
        stopTimer();
        // Fill any unanswered questions if time ran out
        for (int i = currentReview.size(); i < activeQuiz.questions.size(); i++) {
            Question q = activeQuiz.questions.get(i);
            currentReview.add(new AnswerRecord(q.text, "(No Answer)", q.options[q.correctIndex], false, q.explanation));
        }

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        lastAttempt = new QuizAttempt(
                activeQuiz.id, activeQuiz.title, activeQuiz.category,
                currentScore, activeQuiz.questions.size(),
                elapsedSeconds, stamp, currentReview
        );
        appData.attempts.add(lastAttempt);
        saveData();
        navigateTo("RESULTS");
    }

    // ========================= VIEW 2B: RESULTS & REVIEW =========================

    private JComponent buildResultsView() {
        JPanel page = new JPanel(new BorderLayout(0, 20));
        page.setBackground(theme.bg);
        page.setBorder(new EmptyBorder(24, 36, 24, 36));

        // Summary Header Card
        JPanel summaryCard = createCardPanel(new BorderLayout(24, 0));
        AccuracyGaugePanel gauge = new AccuracyGaugePanel(lastAttempt.percentage);
        gauge.setPreferredSize(new Dimension(170, 170));

        JPanel infoCol = new JPanel();
        infoCol.setLayout(new BoxLayout(infoCol, BoxLayout.Y_AXIS));
        infoCol.setOpaque(false);

        JLabel title = new JLabel(lastAttempt.quizTitle + " - Results");
        title.setForeground(theme.text);
        title.setFont(new Font("SansSerif", Font.BOLD, 22));

        JLabel scoreText = new JLabel("Score: " + lastAttempt.score + " / " + lastAttempt.total +
                "   |   Time Taken: " + formatTime(lastAttempt.durationSeconds));
        scoreText.setForeground(theme.accent);
        scoreText.setFont(new Font("SansSerif", Font.BOLD, 16));

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        btnRow.setOpaque(false);
        btnRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JButton retakeBtn = createPrimaryButton("Retake Quiz");
        retakeBtn.addActionListener(e -> startQuiz(activeQuiz));

        JButton trackerBtn = createSecondaryButton("Progress Tracker");
        trackerBtn.addActionListener(e -> navigateTo("TRACKER"));

        JButton dashBtn = createSecondaryButton("Back to Dashboard");
        dashBtn.addActionListener(e -> navigateTo("DASHBOARD"));

        btnRow.add(retakeBtn);
        btnRow.add(trackerBtn);
        btnRow.add(dashBtn);

        infoCol.add(Box.createVerticalStrut(18));
        infoCol.add(title);
        infoCol.add(Box.createVerticalStrut(10));
        infoCol.add(scoreText);
        infoCol.add(Box.createVerticalStrut(20));
        infoCol.add(btnRow);

        summaryCard.add(gauge, BorderLayout.WEST);
        summaryCard.add(infoCol, BorderLayout.CENTER);
        page.add(summaryCard, BorderLayout.NORTH);

        // Question-by-Question Review
        JPanel reviewList = new JPanel();
        reviewList.setLayout(new BoxLayout(reviewList, BoxLayout.Y_AXIS));
        reviewList.setBackground(theme.bg);

        JLabel revHeading = new JLabel("Question-by-Question Review");
        revHeading.setForeground(theme.text);
        revHeading.setFont(new Font("SansSerif", Font.BOLD, 16));
        revHeading.setBorder(new EmptyBorder(0, 0, 10, 0));
        reviewList.add(revHeading);

        int idx = 1;
        for (AnswerRecord rec : lastAttempt.review) {
            JPanel item = createCardPanel(new BorderLayout(0, 6));
            item.setMaximumSize(new Dimension(Integer.MAX_VALUE, 150));

            JLabel qLbl = new JLabel("<html><b>Q" + idx++ + ": " + escapeHtml(rec.questionText) + "</b></html>");
            qLbl.setForeground(theme.text);
            qLbl.setFont(new Font("SansSerif", Font.PLAIN, 14));

            String status = rec.correct ? "CORRECT" : "INCORRECT";
            JLabel ansLbl = new JLabel("<html><span style='color:" + toHex(rec.correct ? theme.success : theme.danger) +
                    "'><b>[" + status + "]</b></span>  Your Answer: <b>" + escapeHtml(rec.selectedOption) +
                    "</b>  |  Correct Answer: <b>" + escapeHtml(rec.correctOption) + "</b></html>");
            ansLbl.setForeground(theme.muted);
            ansLbl.setFont(new Font("SansSerif", Font.PLAIN, 13));

            item.add(qLbl, BorderLayout.NORTH);
            item.add(ansLbl, BorderLayout.CENTER);

            if (rec.explanation != null && !rec.explanation.isEmpty()) {
                JLabel expLbl = new JLabel("<html><i>Explanation: " + escapeHtml(rec.explanation) + "</i></html>");
                expLbl.setForeground(theme.muted);
                expLbl.setFont(new Font("SansSerif", Font.PLAIN, 12));
                item.add(expLbl, BorderLayout.SOUTH);
            }

            reviewList.add(item);
            reviewList.add(Box.createVerticalStrut(10));
        }

        page.add(createStyledScrollPane(reviewList), BorderLayout.CENTER);
        return page;
    }

    // ========================= VIEW 3: QUIZ MAKER =========================

    private static class QuestionRowData {
        String text = "";
        String[] options = {"", "", "", ""};
        int correctIndex = 0;
        String explanation = "";

        QuestionRowData() {}

        QuestionRowData(Question q) {
            this.text = q.text;
            this.options = Arrays.copyOf(q.options, 4);
            this.correctIndex = q.correctIndex;
            this.explanation = q.explanation;
        }
    }

    private JComponent buildMakerView() {
        JPanel page = new JPanel(new BorderLayout(0, 16));
        page.setBackground(theme.bg);
        page.setBorder(new EmptyBorder(20, 28, 20, 28));

        // Quiz Metadata Card
        JPanel metaCard = createCardPanel(new BorderLayout(0, 12));

        JPanel headingRow = new JPanel(new BorderLayout());
        headingRow.setOpaque(false);
        JLabel heading = new JLabel(editingQuiz == null ? "Create New Quiz" : "Edit Quiz: " + editingQuiz.title);
        heading.setForeground(theme.text);
        heading.setFont(new Font("SansSerif", Font.BOLD, 18));

        JPanel topActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        topActions.setOpaque(false);
        JButton jsonBtn = createSecondaryButton("Import / Export JSON");
        JButton addQBtn = createSecondaryButton("+ Add Question");
        JButton saveBtn = createPrimaryButton("Save Quiz");
        JButton cancelBtn = createSecondaryButton("Cancel");
        topActions.add(jsonBtn);
        topActions.add(addQBtn);
        topActions.add(saveBtn);
        topActions.add(cancelBtn);

        headingRow.add(heading, BorderLayout.WEST);
        headingRow.add(topActions, BorderLayout.EAST);

        JPanel metaFields = new JPanel(new GridLayout(1, 3, 14, 0));
        metaFields.setOpaque(false);

        JTextField titleField = createStyledTextField(editingQuiz == null ? "" : editingQuiz.title, 20);
        JTextField categoryField = createStyledTextField(editingQuiz == null ? "General" : editingQuiz.category, 15);
        JTextField timeField = createStyledTextField(editingQuiz == null ? "180" : String.valueOf(editingQuiz.timeLimitSeconds), 8);

        metaFields.add(labeledField("Quiz Title", titleField));
        metaFields.add(labeledField("Category", categoryField));
        metaFields.add(labeledField("Time Limit (seconds, 0 = untimed)", timeField));

        metaCard.add(headingRow, BorderLayout.NORTH);
        metaCard.add(metaFields, BorderLayout.CENTER);
        page.add(metaCard, BorderLayout.NORTH);

        // Dynamic Questions State
        List<QuestionRowData> drafts = new ArrayList<>();
        if (editingQuiz != null) {
            for (Question q : editingQuiz.questions) drafts.add(new QuestionRowData(q));
        } else {
            drafts.add(new QuestionRowData());
        }

        JPanel questionsListPanel = new JPanel();
        questionsListPanel.setLayout(new BoxLayout(questionsListPanel, BoxLayout.Y_AXIS));
        questionsListPanel.setBackground(theme.bg);

        Runnable[] rebuildRowsRef = new Runnable[1];
        rebuildRowsRef[0] = () -> {
            questionsListPanel.removeAll();
            for (int i = 0; i < drafts.size(); i++) {
                final int idx = i;
                QuestionRowData d = drafts.get(i);
                JPanel qCard = createCardPanel(new BorderLayout(0, 10));
                qCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 290));

                JPanel bar = new JPanel(new BorderLayout());
                bar.setOpaque(false);
                JLabel qNum = new JLabel("Question #" + (idx + 1));
                qNum.setForeground(theme.accent);
                qNum.setFont(new Font("SansSerif", Font.BOLD, 14));

                JPanel rowBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
                rowBtns.setOpaque(false);
                JButton upBtn = createSmallButton("Up");
                upBtn.setEnabled(idx > 0);
                upBtn.addActionListener(e -> {
                    Collections.swap(drafts, idx, idx - 1);
                    rebuildRowsRef[0].run();
                });

                JButton downBtn = createSmallButton("Down");
                downBtn.setEnabled(idx < drafts.size() - 1);
                downBtn.addActionListener(e -> {
                    Collections.swap(drafts, idx, idx + 1);
                    rebuildRowsRef[0].run();
                });

                JButton rmBtn = createDangerSmallButton("Remove");
                rmBtn.setEnabled(drafts.size() > 1);
                rmBtn.addActionListener(e -> {
                    drafts.remove(idx);
                    rebuildRowsRef[0].run();
                });

                rowBtns.add(upBtn);
                rowBtns.add(downBtn);
                rowBtns.add(rmBtn);
                bar.add(qNum, BorderLayout.WEST);
                bar.add(rowBtns, BorderLayout.EAST);

                JPanel form = new JPanel(new GridLayout(0, 1, 0, 8));
                form.setOpaque(false);

                JTextField qText = createStyledTextField(d.text, 40);
                qText.getDocument().addDocumentListener(new SimpleDocListener(() -> d.text = qText.getText()));
                form.add(labeledField("Question Prompt", qText));

                JPanel optsGrid = new JPanel(new GridLayout(2, 2, 10, 6));
                optsGrid.setOpaque(false);
                String[] optLabels = {"Option A (1)", "Option B (2)", "Option C (3)", "Option D (4)"};
                for (int o = 0; o < 4; o++) {
                    final int optIdx = o;
                    JTextField optField = createStyledTextField(d.options[o], 20);
                    optField.getDocument().addDocumentListener(new SimpleDocListener(() -> d.options[optIdx] = optField.getText()));
                    optsGrid.add(labeledField(optLabels[o], optField));
                }
                form.add(optsGrid);

                JPanel bottomRow = new JPanel(new GridLayout(1, 2, 12, 0));
                bottomRow.setOpaque(false);
                JComboBox<String> correctBox = createStyledComboBox(new String[]{"Option A (1)", "Option B (2)", "Option C (3)", "Option D (4)"});
                correctBox.setSelectedIndex(d.correctIndex);
                correctBox.addActionListener(e -> d.correctIndex = correctBox.getSelectedIndex());

                JTextField expField = createStyledTextField(d.explanation, 25);
                expField.getDocument().addDocumentListener(new SimpleDocListener(() -> d.explanation = expField.getText()));

                bottomRow.add(labeledField("Correct Answer", correctBox));
                bottomRow.add(labeledField("Explanation (optional)", expField));
                form.add(bottomRow);

                qCard.add(bar, BorderLayout.NORTH);
                qCard.add(form, BorderLayout.CENTER);

                questionsListPanel.add(qCard);
                questionsListPanel.add(Box.createVerticalStrut(12));
            }
            questionsListPanel.revalidate();
            questionsListPanel.repaint();
        };

        rebuildRowsRef[0].run();

        addQBtn.addActionListener(e -> {
            drafts.add(new QuestionRowData());
            rebuildRowsRef[0].run();
        });

        cancelBtn.addActionListener(e -> {
            editingQuiz = null;
            navigateTo("DASHBOARD");
        });

        saveBtn.addActionListener(e -> {
            String title = titleField.getText().trim();
            String cat = categoryField.getText().trim();
            if (title.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Please enter a quiz title.", "Validation", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (cat.isEmpty()) cat = "General";
            int limit;
            try {
                limit = Math.max(0, Integer.parseInt(timeField.getText().trim()));
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Time limit must be a valid non-negative integer.", "Validation", JOptionPane.WARNING_MESSAGE);
                return;
            }

            List<Question> finalQuestions = new ArrayList<>();
            for (int i = 0; i < drafts.size(); i++) {
                QuestionRowData d = drafts.get(i);
                if (d.text.trim().isEmpty()) {
                    JOptionPane.showMessageDialog(this, "Question #" + (i + 1) + " prompt cannot be empty.", "Validation", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                for (int o = 0; o < 4; o++) {
                    if (d.options[o].trim().isEmpty()) {
                        JOptionPane.showMessageDialog(this, "All 4 options in Question #" + (i + 1) + " must be filled.", "Validation", JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                }
                finalQuestions.add(new Question(
                        d.text.trim(),
                        new String[]{d.options[0].trim(), d.options[1].trim(), d.options[2].trim(), d.options[3].trim()},
                        d.correctIndex,
                        d.explanation.trim()
                ));
            }

            if (editingQuiz != null) {
                editingQuiz.title = title;
                editingQuiz.category = cat;
                editingQuiz.timeLimitSeconds = limit;
                editingQuiz.questions = finalQuestions;
            } else {
                appData.quizzes.add(new Quiz(
                        "custom-" + UUID.randomUUID().toString().substring(0, 8),
                        title, cat, limit, true, finalQuestions
                ));
            }
            saveData();
            editingQuiz = null;
            navigateTo("DASHBOARD");
        });

        // Pure-Java JSON Import/Export Modal
        jsonBtn.addActionListener(e -> {
            List<Question> previewQs = new ArrayList<>();
            for (QuestionRowData d : drafts) {
                previewQs.add(new Question(d.text, d.options, d.correctIndex, d.explanation));
            }
            int limit = 180;
            try { limit = Integer.parseInt(timeField.getText().trim()); } catch (Exception ignored) {}
            Quiz temp = new Quiz("export", titleField.getText().trim(), categoryField.getText().trim(), limit, true, previewQs);

            JDialog dialog = new JDialog(this, "Import / Export Quiz JSON", true);
            dialog.setSize(640, 480);
            dialog.setLocationRelativeTo(this);
            JPanel dp = new JPanel(new BorderLayout(0, 12));
            dp.setBackground(theme.bg);
            dp.setBorder(new EmptyBorder(16, 16, 16, 16));

            JTextArea area = new JTextArea(MiniJson.toJson(temp));
            area.setFont(new Font("Monospaced", Font.PLAIN, 13));
            area.setBackground(theme.inputBg);
            area.setForeground(theme.text);
            area.setCaretColor(theme.accent);

            JPanel dBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            dBtns.setOpaque(false);
            JButton importBtn = createPrimaryButton("Load JSON into Editor");
            JButton closeBtn = createSecondaryButton("Close");

            importBtn.addActionListener(ev -> {
                try {
                    Quiz parsed = MiniJson.parseQuiz(area.getText());
                    titleField.setText(parsed.title);
                    categoryField.setText(parsed.category);
                    timeField.setText(String.valueOf(parsed.timeLimitSeconds));
                    drafts.clear();
                    for (Question q : parsed.questions) drafts.add(new QuestionRowData(q));
                    if (drafts.isEmpty()) drafts.add(new QuestionRowData());
                    rebuildRowsRef[0].run();
                    dialog.dispose();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(dialog, "Invalid JSON format: " + ex.getMessage(),
                            "JSON Parse Error", JOptionPane.ERROR_MESSAGE);
                }
            });
            closeBtn.addActionListener(ev -> dialog.dispose());

            dBtns.add(importBtn);
            dBtns.add(closeBtn);
            dp.add(createStyledScrollPane(area), BorderLayout.CENTER);
            dp.add(dBtns, BorderLayout.SOUTH);
            dialog.setContentPane(dp);
            dialog.setVisible(true);
        });

        page.add(createStyledScrollPane(questionsListPanel), BorderLayout.CENTER);
        return page;
    }

    // ========================= VIEW 4: PROGRESS TRACKER =========================

    private JComponent buildTrackerView() {
        JPanel page = new JPanel(new BorderLayout(0, 18));
        page.setBackground(theme.bg);
        page.setBorder(new EmptyBorder(24, 28, 24, 28));

        // Top Charts Row
        JPanel chartsRow = new JPanel(new GridLayout(1, 2, 16, 0));
        chartsRow.setOpaque(false);
        chartsRow.setPreferredSize(new Dimension(100, 250));

        JPanel trendCard = createCardPanel(new BorderLayout(0, 8));
        JLabel trendTitle = new JLabel("Score Trend (Recent Attempts)");
        trendTitle.setForeground(theme.text);
        trendTitle.setFont(new Font("SansSerif", Font.BOLD, 15));
        trendCard.add(trendTitle, BorderLayout.NORTH);
        trendCard.add(new ScoreTrendPanel(appData.attempts), BorderLayout.CENTER);

        JPanel catCard = createCardPanel(new BorderLayout(0, 8));
        JLabel catTitle = new JLabel("Category Performance (Avg %)");
        catTitle.setForeground(theme.text);
        catTitle.setFont(new Font("SansSerif", Font.BOLD, 15));
        catCard.add(catTitle, BorderLayout.NORTH);
        catCard.add(new CategoryChartPanel(appData.attempts), BorderLayout.CENTER);

        chartsRow.add(trendCard);
        chartsRow.add(catCard);
        page.add(chartsRow, BorderLayout.NORTH);

        // Attempt History Table Card
        JPanel historyCard = createCardPanel(new BorderLayout(0, 12));

        JPanel histHeader = new JPanel(new BorderLayout());
        histHeader.setOpaque(false);
        JLabel histTitle = new JLabel("Attempt History");
        histTitle.setForeground(theme.text);
        histTitle.setFont(new Font("SansSerif", Font.BOLD, 16));

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        controls.setOpaque(false);
        JTextField searchBox = createStyledTextField("", 18);
        JButton resetBtn = createDangerButton("Reset History");

        controls.add(new JLabel("Filter:") {{ setForeground(theme.muted); }});
        controls.add(searchBox);
        controls.add(resetBtn);

        histHeader.add(histTitle, BorderLayout.WEST);
        histHeader.add(controls, BorderLayout.EAST);

        String[] cols = {"Date & Time", "Quiz Title", "Category", "Score", "Accuracy", "Duration"};
        DefaultTableModel model = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) { return false; }
        };

        Runnable populateTable = () -> {
            model.setRowCount(0);
            String q = searchBox.getText().trim().toLowerCase();
            for (int i = appData.attempts.size() - 1; i >= 0; i--) {
                QuizAttempt a = appData.attempts.get(i);
                if (q.isEmpty() || a.quizTitle.toLowerCase().contains(q) || a.category.toLowerCase().contains(q)) {
                    model.addRow(new Object[]{
                            a.timestamp,
                            a.quizTitle,
                            a.category,
                            a.score + " / " + a.total,
                            String.format("%.1f%%", a.percentage),
                            formatTime(a.durationSeconds)
                    });
                }
            }
        };
        populateTable.run();
        searchBox.getDocument().addDocumentListener(new SimpleDocListener(populateTable));

        resetBtn.addActionListener(e -> {
            int ok = JOptionPane.showConfirmDialog(this,
                    "Clear all attempt history? Your quizzes will remain intact.",
                    "Reset History", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok == JOptionPane.YES_OPTION) {
                appData.attempts.clear();
                saveData();
                rebuildUI();
            }
        });

        JTable table = new JTable(model);
        table.setRowHeight(32);
        table.setBackground(theme.surface);
        table.setForeground(theme.text);
        table.setGridColor(theme.border);
        table.setSelectionBackground(theme.accent);
        table.setSelectionForeground(theme.accentText);
        table.setFont(new Font("SansSerif", Font.PLAIN, 13));

        JTableHeader th = table.getTableHeader();
        th.setBackground(theme.bg);
        th.setForeground(theme.muted);
        th.setFont(new Font("SansSerif", Font.BOLD, 13));

        historyCard.add(histHeader, BorderLayout.NORTH);
        historyCard.add(createStyledScrollPane(table), BorderLayout.CENTER);
        page.add(historyCard, BorderLayout.CENTER);
        return page;
    }

    // ========================= CUSTOM GRAPHICS2D CHARTS =========================

    private class AccuracyGaugePanel extends JPanel {
        private final double pct;

        AccuracyGaugePanel(double pct) {
            this.pct = pct;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int size = Math.min(getWidth(), getHeight()) - 24;
            int x = (getWidth() - size) / 2;
            int y = (getHeight() - size) / 2;

            g2.setStroke(new BasicStroke(14, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(theme.border);
            g2.drawOval(x, y, size, size);

            Color ringColor = pct >= 70 ? theme.success : (pct >= 40 ? theme.warning : theme.danger);
            g2.setColor(ringColor);
            int angle = (int) Math.round((pct / 100.0) * 360.0);
            g2.drawArc(x, y, size, size, 90, -angle);

            g2.setFont(new Font("SansSerif", Font.BOLD, 26));
            String label = String.format("%.0f%%", pct);
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(theme.text);
            g2.drawString(label, (getWidth() - fm.stringWidth(label)) / 2, (getHeight() + fm.getAscent()) / 2 - 4);
            g2.dispose();
        }
    }

    private class ScoreTrendPanel extends JPanel {
        private final List<QuizAttempt> attempts;

        ScoreTrendPanel(List<QuizAttempt> attempts) {
            this.attempts = attempts;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth(), h = getHeight();
            if (attempts.isEmpty()) {
                drawCenteredMessage(g2, "Take a quiz to see your score trend.", w, h);
                g2.dispose();
                return;
            }

            int padL = 40, padR = 20, padT = 16, padB = 26;
            int plotW = w - padL - padR;
            int plotH = h - padT - padB;

            // Grid lines (0%, 50%, 100%)
            g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
            for (int pct : new int[]{0, 50, 100}) {
                int y = padT + plotH - (int) (plotH * (pct / 100.0));
                g2.setColor(theme.border);
                g2.drawLine(padL, y, padL + plotW, y);
                g2.setColor(theme.muted);
                g2.drawString(pct + "%", 6, y + 4);
            }

            int start = Math.max(0, attempts.size() - 10);
            List<QuizAttempt> recent = attempts.subList(start, attempts.size());
            int n = recent.size();
            int[] xs = new int[n];
            int[] ys = new int[n];

            for (int i = 0; i < n; i++) {
                xs[i] = n == 1 ? padL + plotW / 2 : padL + (i * plotW) / (n - 1);
                ys[i] = padT + plotH - (int) (plotH * (recent.get(i).percentage / 100.0));
            }

            g2.setColor(theme.accent);
            g2.setStroke(new BasicStroke(2.5f));
            for (int i = 0; i < n - 1; i++) {
                g2.drawLine(xs[i], ys[i], xs[i + 1], ys[i + 1]);
            }

            for (int i = 0; i < n; i++) {
                g2.setColor(theme.accent);
                g2.fillOval(xs[i] - 4, ys[i] - 4, 8, 8);
                g2.setColor(theme.muted);
                g2.drawString("#" + (start + i + 1), xs[i] - 6, h - 6);
            }
            g2.dispose();
        }
    }

    private class CategoryChartPanel extends JPanel {
        private final List<QuizAttempt> attempts;

        CategoryChartPanel(List<QuizAttempt> attempts) {
            this.attempts = attempts;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth(), h = getHeight();
            if (attempts.isEmpty()) {
                drawCenteredMessage(g2, "No category analytics yet.", w, h);
                g2.dispose();
                return;
            }

            Map<String, List<Double>> byCat = new LinkedHashMap<>();
            for (QuizAttempt a : attempts) {
                byCat.computeIfAbsent(a.category, k -> new ArrayList<>()).add(a.percentage);
            }

            int y = 14;
            int barHeight = 20;
            int labelW = 120;
            int maxBarW = Math.max(60, w - labelW - 65);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 12));

            for (Map.Entry<String, List<Double>> entry : byCat.entrySet()) {
                if (y + barHeight > h - 8) break;
                double avg = entry.getValue().stream().mapToDouble(Double::doubleValue).average().orElse(0);
                String cat = entry.getKey().length() > 15 ? entry.getKey().substring(0, 14) + "…" : entry.getKey();

                g2.setColor(theme.text);
                g2.drawString(cat, 6, y + 14);

                g2.setColor(theme.border);
                g2.fill(new RoundRectangle2D.Double(labelW, y + 2, maxBarW, barHeight - 4, 8, 8));

                int fillW = (int) (maxBarW * (avg / 100.0));
                g2.setColor(theme.accent);
                g2.fill(new RoundRectangle2D.Double(labelW, y + 2, fillW, barHeight - 4, 8, 8));

                g2.setColor(theme.muted);
                g2.drawString(String.format("%.0f%%", avg), labelW + maxBarW + 10, y + 14);
                y += 32;
            }
            g2.dispose();
        }
    }

    private void drawCenteredMessage(Graphics2D g2, String msg, int w, int h) {
        g2.setColor(theme.muted);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 13));
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(msg, (w - fm.stringWidth(msg)) / 2, h / 2);
    }

    // ========================= PURE-JAVA JSON HELPER =========================

    private static class MiniJson {
        static String toJson(Quiz q) {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n");
            sb.append("  \"title\": ").append(quote(q.title)).append(",\n");
            sb.append("  \"category\": ").append(quote(q.category)).append(",\n");
            sb.append("  \"timeLimitSeconds\": ").append(q.timeLimitSeconds).append(",\n");
            sb.append("  \"questions\": [\n");
            for (int i = 0; i < q.questions.size(); i++) {
                Question item = q.questions.get(i);
                sb.append("    {\n");
                sb.append("      \"text\": ").append(quote(item.text)).append(",\n");
                sb.append("      \"options\": [");
                for (int o = 0; o < 4; o++) {
                    if (o > 0) sb.append(", ");
                    sb.append(quote(item.options[o]));
                }
                sb.append("],\n");
                sb.append("      \"correctIndex\": ").append(item.correctIndex).append(",\n");
                sb.append("      \"explanation\": ").append(quote(item.explanation)).append("\n");
                sb.append("    }").append(i < q.questions.size() - 1 ? "," : "").append("\n");
            }
            sb.append("  ]\n}");
            return sb.toString();
        }

        private static String quote(String s) {
            if (s == null) return "\"\"";
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
        }

        @SuppressWarnings("unchecked")
        static Quiz parseQuiz(String json) {
            Parser p = new Parser(json);
            Object root = p.parseValue();
            if (!(root instanceof Map)) throw new IllegalArgumentException("Root must be a JSON object");
            Map<String, Object> map = (Map<String, Object>) root;
            String title = String.valueOf(map.getOrDefault("title", "Imported Quiz"));
            String category = String.valueOf(map.getOrDefault("category", "General"));
            int limit = map.get("timeLimitSeconds") instanceof Number
                    ? ((Number) map.get("timeLimitSeconds")).intValue() : 180;

            List<Question> qs = new ArrayList<>();
            Object qObj = map.get("questions");
            if (qObj instanceof List) {
                for (Object item : (List<Object>) qObj) {
                    if (!(item instanceof Map)) continue;
                    Map<String, Object> qm = (Map<String, Object>) item;
                    String text = String.valueOf(qm.getOrDefault("text", ""));
                    String exp = String.valueOf(qm.getOrDefault("explanation", ""));
                    int corr = qm.get("correctIndex") instanceof Number
                            ? Math.max(0, Math.min(3, ((Number) qm.get("correctIndex")).intValue())) : 0;
                    String[] opts = {"", "", "", ""};
                    if (qm.get("options") instanceof List) {
                        List<Object> ol = (List<Object>) qm.get("options");
                        for (int i = 0; i < Math.min(4, ol.size()); i++) {
                            opts[i] = String.valueOf(ol.get(i));
                        }
                    }
                    qs.add(new Question(text, opts, corr, exp));
                }
            }
            return new Quiz("imported", title, category, limit, true, qs);
        }

        private static class Parser {
            private final String s;
            private int pos = 0;

            Parser(String s) { this.s = s; }

            Object parseValue() {
                skipWs();
                if (pos >= s.length()) throw new IllegalArgumentException("Unexpected end of JSON");
                char c = s.charAt(pos);
                if (c == '{') return parseObject();
                if (c == '[') return parseArray();
                if (c == '"') return parseString();
                if (c == '-' || Character.isDigit(c)) return parseNumber();
                if (s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
                if (s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
                if (s.startsWith("null", pos)) { pos += 4; return null; }
                throw new IllegalArgumentException("Unexpected character '" + c + "' at index " + pos);
            }

            Map<String, Object> parseObject() {
                Map<String, Object> map = new LinkedHashMap<>();
                pos++; // '{'
                skipWs();
                if (pos < s.length() && s.charAt(pos) == '}') { pos++; return map; }
                while (true) {
                    skipWs();
                    String key = parseString();
                    skipWs();
                    expect(':');
                    Object val = parseValue();
                    map.put(key, val);
                    skipWs();
                    if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                    expect('}');
                    return map;
                }
            }

            List<Object> parseArray() {
                List<Object> list = new ArrayList<>();
                pos++; // '['
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
                while (true) {
                    list.add(parseValue());
                    skipWs();
                    if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                    expect(']');
                    return list;
                }
            }

            String parseString() {
                expect('"');
                StringBuilder sb = new StringBuilder();
                while (pos < s.length()) {
                    char c = s.charAt(pos++);
                    if (c == '"') return sb.toString();
                    if (c == '\\' && pos < s.length()) {
                        char esc = s.charAt(pos++);
                        switch (esc) {
                            case 'n': sb.append('\n'); break;
                            case 'r': sb.append('\r'); break;
                            case 't': sb.append('\t'); break;
                            default: sb.append(esc);
                        }
                    } else {
                        sb.append(c);
                    }
                }
                throw new IllegalArgumentException("Unterminated string");
            }

            Number parseNumber() {
                int start = pos;
                while (pos < s.length() && "-0123456789.eE+".indexOf(s.charAt(pos)) >= 0) pos++;
                String num = s.substring(start, pos);
                return num.contains(".") ? Double.parseDouble(num) : Integer.parseInt(num);
            }

            void expect(char c) {
                if (pos >= s.length() || s.charAt(pos) != c)
                    throw new IllegalArgumentException("Expected '" + c + "' at index " + pos);
                pos++;
            }

            void skipWs() {
                while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
            }
        }
    }

    // ========================= UI HELPERS =========================

    private JPanel createCardPanel(LayoutManager layout) {
        JPanel p = new JPanel(layout) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(theme.card);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 24, 24);
                g2.setColor(theme.border);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 24, 24);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(18, 20, 18, 20));
        return p;
    }

    private JButton createPrimaryButton(String text) {
        JButton b = new JButton(text);
        b.setBackground(theme.accent);
        b.setForeground(theme.accentText);
        b.setFont(new Font("SansSerif", Font.BOLD, 13));
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new EmptyBorder(9, 16, 9, 16));
        return b;
    }

    private JButton createSecondaryButton(String text) {
        JButton b = new JButton(text);
        b.setBackground(theme.surface);
        b.setForeground(theme.text);
        b.setFont(new Font("SansSerif", Font.BOLD, 13));
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new CompoundBorder(new LineBorder(theme.border, 1, true), new EmptyBorder(8, 14, 8, 14)));
        return b;
    }

    private JButton createDangerButton(String text) {
        JButton b = new JButton(text);
        b.setBackground(theme.surface);
        b.setForeground(theme.danger);
        b.setFont(new Font("SansSerif", Font.BOLD, 13));
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new CompoundBorder(new LineBorder(theme.danger, 1, true), new EmptyBorder(8, 14, 8, 14)));
        return b;
    }

    private JButton createSmallButton(String text) {
        JButton b = createSecondaryButton(text);
        b.setFont(new Font("SansSerif", Font.BOLD, 11));
        b.setBorder(new CompoundBorder(new LineBorder(theme.border, 1, true), new EmptyBorder(4, 10, 4, 10)));
        return b;
    }

    private JButton createDangerSmallButton(String text) {
        JButton b = createDangerButton(text);
        b.setFont(new Font("SansSerif", Font.BOLD, 11));
        b.setBorder(new CompoundBorder(new LineBorder(theme.danger, 1, true), new EmptyBorder(4, 10, 4, 10)));
        return b;
    }

    private JButton createBottomNavButton(String icon, String text, boolean active) {
        JButton b = new JButton("<html><div style='text-align:center; line-height:1.35'>"
                + "<span style='font-size:20pt'>" + icon + "</span><br>"
                + "<span style='font-size:10pt'>" + text + "</span></div></html>");
        b.setBackground(theme.surface);
        b.setForeground(active ? theme.accent : theme.muted);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setBorder(new EmptyBorder(2, 8, 2, 8));
        return b;
    }

    private JTextField createStyledTextField(String initial, int cols) {
        JTextField tf = new JTextField(initial, cols);
        tf.setBackground(theme.inputBg);
        tf.setForeground(theme.text);
        tf.setCaretColor(theme.accent);
        tf.setFont(new Font("SansSerif", Font.PLAIN, 13));
        tf.setBorder(new CompoundBorder(new LineBorder(theme.border, 1, true), new EmptyBorder(6, 10, 6, 10)));
        return tf;
    }

    private JComboBox<String> createStyledComboBox(String[] items) {
        JComboBox<String> cb = new JComboBox<>(items);
        cb.setBackground(theme.inputBg);
        cb.setForeground(theme.text);
        cb.setFont(new Font("SansSerif", Font.PLAIN, 13));
        return cb;
    }

    private JPanel labeledField(String label, JComponent field) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setOpaque(false);
        JLabel l = new JLabel(label);
        l.setForeground(theme.muted);
        l.setFont(new Font("SansSerif", Font.BOLD, 11));
        p.add(l, BorderLayout.NORTH);
        p.add(field, BorderLayout.CENTER);
        return p;
    }

    private JScrollPane createStyledScrollPane(Component view) {
        JScrollPane sp = new JScrollPane(view);
        sp.setBorder(null);
        sp.getViewport().setBackground(theme.bg);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    private static String formatTime(int totalSeconds) {
        int m = totalSeconds / 60;
        int s = totalSeconds % 60;
        return String.format("%02d:%02d", m, s);
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String toHex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static class SimpleDocListener implements DocumentListener {
        private final Runnable r;
        SimpleDocListener(Runnable r) { this.r = r; }
        public void insertUpdate(DocumentEvent e) { r.run(); }
        public void removeUpdate(DocumentEvent e) { r.run(); }
        public void changedUpdate(DocumentEvent e) { r.run(); }
    }

    // ========================= MAIN =========================

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            new QuizMakerTracker().setVisible(true);
        });
    }
}