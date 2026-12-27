package com.omrade.alarmin;

public class Setup {

	private final static boolean FORCED_DEBUG_MODE = false;

	// Не переименовывай, используется в ant build.xml
	private final static boolean DEMO_MODE = false;

	// Не трогай, используется в ant build.xml
	private final static boolean FOR_4PDA = false;

	// Запретить рекламу
	private final static boolean FORCED_ADDS_DISABLED = true;


	public final static int NOTIFY_ALARM_ACTIVE = 10;
	public final static int NOTIFY_ALARM_ALERTING = 11;
	public final static int NOTIFY_TASK = 20;
	public final static int NOTIFY_BIRTHDAY = 30;

	public static final int LOADER_ALARMS = 10;
	public static final int LOADER_TASKS = 20;
	public static final int LOADER_BIRTHDAYS = 30;
	public static final int LOADER_LANGUAGES = 40;

	/*
	 * Intent-filters Warning! Если будешь менять названия, обязательно поменяй в
	 * AndroidManifest.xml
	 */
	// @formatter:off
	public final static String INTENT_ACTION_SETTINGS_CHANGED = "com.omrade.alarmin.SETTINGS_CHANGED";
	public final static String INTENT_ACTION_DATABASE_REOPENED = "com.omrade.alarmin.DATABASE_REOPENED";
	public final static String INTENT_ACTION_ALARM_ALERT_ON_TIMER = "com.omrade.alarmin.ALARM_ALERT_ON_TIMER";
	public final static String INTENT_ACTION_ALARM_ALERT_SERVICE_STOP = "com.omrade.alarmin.ALARM_ALERT_SERVICE_STOP";
	public final static String INTENT_ACTION_ALARM_ALERT_SERVICE_CHECK = "com.omrade.alarmin.ALARM_ALERT_SERVICE_CHECK";
	public final static String INTENT_ACTION_ALARM_ALERT_ACTIVITY_FINISH = "com.omrade.alarmin.ALARM_ALERT_ACTIVITY_FINISH";
	public final static String INTENT_ACTION_ALARM_UPDATE_STATUSBAR_AND_WIDGETS = "com.omrade.alarmin.ALARM_UPDATE_STATUSBAR_AND_WIDGETS";
	public final static String INTENT_ACTION_ALARM_TEST_WITH_SCREEN_LOCK = "com.omrade.alarmin.ALARM_TEST_WITH_SCREEN_LOCK";
	public final static String INTENT_ACTION_TASK_ALERT = "com.omrade.alarmin.TASK_ALERT";
	public final static String INTENT_ACTION_BIRTHDAY_ALERT = "com.omrade.alarmin.BIRTHDAY_ALERT";
	public final static String INTENT_ACTION_CHECK_ALARM_SET = "com.omrade.alarmin.CHECK_ALARM_SET";
	// @formatter:on

	public static boolean isChangeLanguageEnabled() {
		return isDebug() || isDemo();
	}

	public static boolean for4PDA() {
		return FOR_4PDA;
	}

	public static boolean isAdModEnabled() {
		return (!for4PDA() || isDebug()) && !FORCED_ADDS_DISABLED;
	}

	public static boolean isDebug() {
		return FORCED_DEBUG_MODE || (BuildConfig.DEBUG && !isDemo());
	}

	public static boolean isDemo() {
		return DEMO_MODE;
	}

}
