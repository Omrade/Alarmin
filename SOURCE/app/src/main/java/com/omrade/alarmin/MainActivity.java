package com.omrade.alarmin;

import com.omrade.alarmin.clock.ClockTool;
import com.omrade.alarmin.expressive.ClassicToolFragment;
import com.omrade.alarmin.expressive.StopwatchKeys;
import com.omrade.alarmin.expressive.ClassicHistoryMenu;
import android.view.KeyEvent;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.ViewTreeLifecycleOwner;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.EnumMap;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import android.app.Activity;
import android.app.Fragment;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import android.text.format.DateUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.LayoutParams;
import android.widget.Button;
import android.widget.LinearLayout;

import com.example.android.common.view.SlidingTabLayout;
import com.omrade.alarmin.alarms.AlarmAlertService;
import com.omrade.alarmin.alarms.AlarmListFragment;
import com.omrade.alarmin.events.EventsFragment;
import com.omrade.alarmin.database.DatabaseActivity;
import com.omrade.alarmin.language.LanguageActivity;
import com.omrade.alarmin.settings.SettingsActivity;
import com.omrade.alarmin.settings.SettingsValues;
import com.omrade.alarmin.tasks.TaskListFragment;
import com.gmail.sikambr.alib.AppUtils;
import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment.ButtonKind;
import com.gmail.sikambr.alib.MessageDialogFragment.DialogType;

public class MainActivity extends CustomActivity implements View.OnClickListener, LifecycleOwner {

    private static final String PAGE_INDEX = "tab";

    private LocalPagerAdapter pagerAdapter;
    private static final String STATE_SECTION = "classic_section_key";
    private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
    private int createdTheme;
    private String pendingSection;
    private SlidingTabLayout tabsPanel;

    @Override public Lifecycle getLifecycle() { return lifecycle; }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (pagerAdapter != null && pagerAdapter.getCurrentParam() == PageParam.STOPWATCH
                && StopwatchKeys.dispatch(this, event)) return true;
        return super.dispatchKeyEvent(event);
    }

    private LinearLayout logLayout;
    private PageParam[] pages;
    private static PageParam[] pagesFor(Context context) {
        var visible = NavSection.visibleOrder(context);
        PageParam[] result = new PageParam[visible.size()];
        for (int i = 0; i < result.length; i++) result[i] = PageParam.valueOf(visible.get(i).name());
        return result;
    }

    private static String legacyTarget(int tab) {
        NavSection section = NavSection.fromLegacy(tab);
        return section != null ? section.key : "";
    }

    private void openPage(String key) {
        // A hidden or unknown section falls back to the first visible tab in the current order.
        int position = 0;
        for (int i = 0; i < pages.length; i++) {
            if (pages[i].section.key.equals(key)) {
                position = i;
                break;
            }
        }
        pagerAdapter.setCurrentPageIndex(position);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra(PAGE_INDEX)) {
            String target = legacyTarget(intent.getIntExtra(PAGE_INDEX, -1));
            if (java.util.Arrays.equals(pages, pagesFor(this))) {
                pendingSection = null;
                openPage(target);
            } else {
                // onResume will recreate the pager using the new order.
                pendingSection = target;
            }
        }
    }

    private MainActivityReceiver localReceiver;
    private NewDayHandler newDayHandler;

    private long currentDateMillis;

    public static final PageParam[] PAGE_PARAMS = PageParam.values();

    public enum PageParam {
        ALARMS(R.drawable.notify_alarm, AlarmListFragment.class,
                AlarmListFragment.TABLE_CONTENT_URI, R.id.classic_tab_alarms),
        TASKS(R.drawable.notify_task, TaskListFragment.class,
                TaskListFragment.TABLE_CONTENT_URI, R.id.classic_tab_tasks),
        EVENTS(R.drawable.notify_birthday, EventsFragment.class, null, R.id.classic_tab_events),
        STOPWATCH(ClockTool.STOPWATCH, R.id.classic_tab_stopwatch),
        TIMER(ClockTool.TIMER, R.id.classic_tab_timer),
        WORLD(ClockTool.WORLD, R.id.classic_tab_world);

        public final NavSection section = NavSection.valueOf(name());
        public final int notifyIconId, tabId;
        public final boolean canTemplate;
        public final Class<? extends Fragment> fragmentClass;
        public final Uri contentUri;
        public final ClockTool tool;

        PageParam(int notify, Class<? extends Fragment> fragment, Uri uri, int id) {
            notifyIconId = notify;
            tabId = id;
            canTemplate = fragment == AlarmListFragment.class || fragment == TaskListFragment.class;
            fragmentClass = fragment;
            contentUri = uri;
            tool = null;
        }

        PageParam(ClockTool tool, int id) {
            notifyIconId = 0;
            tabId = id;
            canTemplate = false;
            fragmentClass = ClassicToolFragment.class;
            this.tool = tool;
            contentUri = null;
        }

        String tag() { return "classic:" + section.key; }

        public PendingIntent createStartActivityPendingIntent(Context context) {
            // Preserve the request codes and tab protocol of already issued PendingIntents.
            int legacy = switch (this) {
                case ALARMS -> 0;
                case TASKS -> 1;
                case EVENTS -> 2;
                case STOPWATCH -> 3;
                case TIMER -> 4;
                case WORLD -> 5;
            };
            return PendingIntent.getActivity(context, legacy, RouterActivity.intent(context, legacy),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        }
    }

	@Override
	protected void onCreate(Bundle savedInstanceState) {

		super.onCreate(savedInstanceState);
        // Compose needs a window owner in addition to the per-page view owners.
        ViewTreeLifecycleOwner.set(getWindow().getDecorView(), this);
        lifecycle.setCurrentState(Lifecycle.State.CREATED);
        createdTheme = SettingsValues.getValues(this).themeId;

		if (Log.LOGD)
			Log.d(getClass(), "onCreate", "Locale.getDefault()=" + Locale.getDefault());

		if (Setup.isDebug())
			setTitle(getTitle() + " " + AppUtils.getVersionText(this));
		else if (Setup.for4PDA())
			setTitle(getTitle() + " [4pda]");

		setContentView(R.layout.main);

		// ViewPager
		LinearLayout pagerLayout = (LinearLayout) findViewById(R.id.pager_layout);
		
		tabsPanel = new SlidingTabLayout(this);
        tabsPanel.setId(R.id.classic_tabs);
        tabsPanel.setSaveEnabled(false);
		pagerLayout.addView(tabsPanel, new ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
		
		ViewPager viewPager = new LocalViewPager(this);
		viewPager.setId(R.id.pager_id);
		pagerLayout.addView(viewPager, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 0));
		
		pages = pagesFor(this);
        viewPager.setSaveEnabled(false);
        pagerAdapter = new LocalPagerAdapter(this, viewPager, pages);
        int[] icons = new int[pages.length];
        int[] ids = new int[pages.length];
        for (int i = 0; i < pages.length; i++) {
            icons[i] = pages[i].section.icon(this);
            ids[i] = pages[i].tabId;
        }
        tabsPanel.setNavigation(icons, ids, UiSettings.sectionLabels(this));
        tabsPanel.setViewPager(viewPager);
        tabsPanel.setVisibility(pages.length > 1 ? View.VISIBLE : View.GONE);
        String target;
        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_SECTION)) {
            target = savedInstanceState.getString(STATE_SECTION);
        } else if (savedInstanceState == null && getIntent().hasExtra(PAGE_INDEX)) {
            target = legacyTarget(getIntent().getIntExtra(PAGE_INDEX, -1));
        } else {
            NavSection previous = NavSection.selected(this);
            target = previous == null ? null : previous.key;
        }
        openPage(target);

        // log
		logLayout = (LinearLayout) findViewById(R.id.log_layout);

		((Button) findViewById(R.id.log_open_action)).setOnClickListener(this);
		((Button) findViewById(R.id.log_clear_action)).setOnClickListener(this);

		newDayHandler = new NewDayHandler(this);

	}

	public static PendingIntent createStartActivityPendingIntent(Context context) {
		return PageParam.ALARMS.createStartActivityPendingIntent(context);
    }

    @Override
	protected void onSaveInstanceState(Bundle state) {
		super.onSaveInstanceState(state);
		if (pagerAdapter != null)
			state.putString(STATE_SECTION, pendingSection != null
                    ? pendingSection : pagerAdapter.getCurrentParam().section.key);
	}

	@Override
	public void onDestroy() {
		if (Log.LOGD)
			Log.d(getClass(), "onDestroy", "Locale.getDefault()=" + Locale.getDefault());
		if (newDayHandler != null) {
			newDayHandler.release();
			newDayHandler = null;
		}
        lifecycle.setCurrentState(Lifecycle.State.DESTROYED);
		super.onDestroy();
	}

	@Override
	public void onStart() {
		super.onStart();
        lifecycle.setCurrentState(Lifecycle.State.STARTED);
        PlatformAlarm.requestNotifications(this);
        if (localReceiver == null) {
            localReceiver = new MainActivityReceiver();
            localReceiver.register(this);
        }
		
		if (Log.LOGD)
			Log.d(getClass(), "onStart", "Locale.getDefault()=" + Locale.getDefault());
		
		if (newDayHandler != null)
			newDayHandler.start();
		
		long newCurrentDateMillis = Misc.currentDateMillis();
		if (currentDateMillis != newCurrentDateMillis) {
			if (currentDateMillis != 0)
				if (pagerAdapter != null)
					pagerAdapter.newDay(AppUtils.formatLog(getClass(), "onStart"));
			currentDateMillis = newCurrentDateMillis;
		}
		
	}

	@Override
	public void onPause() {

        lifecycle.setCurrentState(Lifecycle.State.STARTED);
		super.onPause();
		if (Log.LOGD)
			Log.d(getClass(), "onPause", "Locale.getDefault()=" + Locale.getDefault());
	}

	@Override
	public void onResume() {
		

		
		super.onResume();
        lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        if (UiSettings.expressive(this)) {
            startActivity(new Intent(this, RouterActivity.class));
            finish();
            return;
        }
        MainReceiver.onHomeResumed(this);
        if (createdTheme != SettingsValues.getValues(this).themeId
                || !java.util.Arrays.equals(pages, pagesFor(this))) {
            recreate();
            return;
        }
        if (pendingSection != null) {
            openPage(pendingSection);
            pendingSection = null;
        }

		if (Log.LOGD)
			Log.d(getClass(), "onResume", "Locale.getDefault()=" + Locale.getDefault());
		
        tabsPanel.setLabels(UiSettings.sectionLabels(this));
        logLayout.setVisibility(SettingsValues.getValues(this).logEnabled ? View.VISIBLE : View.GONE);
		
	}

	@Override
	public void onStop() {
        lifecycle.setCurrentState(Lifecycle.State.CREATED);
		super.onStop();
		if (Log.LOGD)
			Log.d(getClass(), "onStop", "Locale.getDefault()=" + Locale.getDefault());

		// localReceiver
		if (localReceiver != null) {
			localReceiver.unregister(this);
			localReceiver = null;
		}
		
		// newDayHandler
		if (newDayHandler != null)
			newDayHandler.stop();

		}

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {

		if (Log.LOGD)
			Log.d(getClass(), "onCreateOptionsMenu");

		getMenuInflater().inflate(R.menu.main_options, menu);

		// Test
		MenuItem testItem = menu.findItem(R.id.action_test);
		if (testItem != null)
			testItem.setVisible(Setup.isDebug());

		// Language
		MenuItem langItem = menu.findItem(R.id.action_language);
		if (langItem != null)
			langItem.setVisible(true);

		pagerAdapter.setOptionsMenu(menu);
		return true;
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		switch (item.getItemId()) {
		case R.id.action_test:
			testOdnako();
			return true;
		case R.id.action_language:
			startActivity(new Intent(this, LanguageActivity.class));
			return true;
        case R.id.action_stopwatch_face:
            if (pagerAdapter.getCurrentParam() == PageParam.STOPWATCH)
                ClockTool.STOPWATCH.chooseStyle(this, R.string.stopwatch_face, () -> {});
            return true;
		case R.id.action_settings:
			startActivity(new Intent(this, SettingsActivity.class));
			return true;
		case R.id.action_database:
			startActivity(new Intent(this, DatabaseActivity.class));
			return true;
		case R.id.action_permissions:
			startActivity(new Intent(this, PermissionsActivity.class));
			return true;
		case R.id.action_about:
			startActivity(new Intent(this, AboutActivity.class));
			return true;
		}
		
		if (pagerAdapter != null) {
			Fragment fragment = pagerAdapter.getCurrentFragment();
			if (fragment != null && fragment.onOptionsItemSelected(item))
				return true;
		}
		
		return super.onOptionsItemSelected(item);
	}

	@Override
	public void onClick(View v) {
		switch (v.getId()) {
		case R.id.log_open_action: {
			UserLog.openLog(this);
			break;
		}
		case R.id.log_clear_action: {
			MessageDialogFragment fragment = MessageDialogFragment.newInstance(getText(R.string.log_clear_confirm), DialogType.CONFIRMATION);
			fragment.setListener(this);
			fragment.setButton(ButtonKind.POSITIVE, android.R.string.yes);
			fragment.setButton(ButtonKind.NEGATIVE, android.R.string.no);
			fragment.action = v.getId();
			fragment.show(getFragmentManager());
			break;
		}
		}
	}

	@Override
	public boolean onDialogClick(CustomDialogFragment fragment, int which) {

		if (which == DialogInterface.BUTTON_POSITIVE) {
			switch (fragment.action) {
			case R.id.log_clear_action:
				UserLog.deleteLogFromUI(this);
				return true;
			}
		}

		if (pagerAdapter != null) {
			Fragment pagerFragment = pagerAdapter.getCurrentFragment();
			if (pagerFragment instanceof CustomDialogFragment.OnDialogClickListener)
				if (((CustomDialogFragment.OnDialogClickListener) pagerFragment).onDialogClick(fragment,
						which))
					return true;
		}
		return super.onDialogClick(fragment, which);
	}

	/*
	 * LocalReceiver
	 */
	static class MainActivityReceiver extends CustomReceiver {
	    
		@Override
		public void receive(Context context, Intent intent) {
			ContentResolver resolver = context.getContentResolver();
			assert resolver != null;
			for (PageParam page : PAGE_PARAMS) {
				if (page.contentUri != null)
					resolver.notifyChange(page.contentUri, null, false);
			}
	    }
		
		void register(Context context) {
			IntentFilter filter = new IntentFilter();
		    filter.addAction(Intent.ACTION_TIME_CHANGED);
		    filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
		    androidx.core.content.ContextCompat.registerReceiver(context, this, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
		}
		
		void unregister(Context context) {
			context.unregisterReceiver(this);
	    }		
	}
	
	/*
	 * NewDayHandler
	 */
	static class NewDayHandler extends Handler {

		private final WeakReference<MainActivity> wrActivity;

		NewDayHandler(MainActivity activity) {
			wrActivity = new WeakReference<MainActivity>(activity);
		}

		private void start() {

			removeCallbacksAndMessages(null);

			long currentMillis = System.currentTimeMillis();
			long nextMillis = Misc.nextDateMillis() + 5 * DateUtils.SECOND_IN_MILLIS;
			long delayedMillis = nextMillis - currentMillis;

			sendEmptyMessageDelayed(0, delayedMillis);
			if (Log.LOGD) {
				Context context = wrActivity.get();
				if (context == null) {
					Log.d(getClass(), "NewDayHandler.start()", "context == null");
					return;
				}
				Log.d(getClass(),
						"NewDayHandler.start()",
						"current: "
								+ UserLog.getMillisText(currentMillis)
								+ " start: "
								+ UserLog.getMillisText(nextMillis) + " delayed: "
								+ Misc.distanceMillisToText(context, delayedMillis));
			}
		}

		public void stop() {
			if (Log.LOGD)
				Log.d(getClass(), "NewDayHandler.stop()");
			removeCallbacksAndMessages(null);
		}

		public void release() {
			if (Log.LOGD)
				Log.d(getClass(), "NewDayHandler.release()");
			wrActivity.clear();
			removeCallbacksAndMessages(null);
		}

		@Override
		public void handleMessage(Message msg) {

			MainActivity activity = wrActivity.get();
			if (activity == null)
				return;

			if (Log.LOGD)
				Log.d(getClass(), "NewDayHandler", "create");

			if (activity.pagerAdapter != null)
				activity.pagerAdapter.newDay(AppUtils.formatLog(getClass(), "handleMessage"));

			start();

		}
	}

	/*
	 * LocalViewPager
	 */
	static class LocalViewPager extends ViewPager {

		ArrayList<ViewPager.OnPageChangeListener> pageChangeListeners = new ArrayList<ViewPager.OnPageChangeListener>();
		
		public LocalViewPager(Context context) {
			super(context);
			super.setOnPageChangeListener(new ViewPager.OnPageChangeListener() {
				@Override
		        public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
					for (ViewPager.OnPageChangeListener listener : pageChangeListeners)
						listener.onPageScrolled(position, positionOffset, positionOffsetPixels);						
				}
				@Override
		        public void onPageSelected(int position) {
					for (ViewPager.OnPageChangeListener listener : pageChangeListeners)
						listener.onPageSelected(position);						
				}
				@Override
		        public void onPageScrollStateChanged(int state) {
					for (ViewPager.OnPageChangeListener listener : pageChangeListeners)
						listener.onPageScrollStateChanged(state);						
				}				
			});
		}
		@Override
		public void setOnPageChangeListener(ViewPager.OnPageChangeListener value) {
			pageChangeListeners.add(value);
		}
	}
	
	/*
	 * LocalPagerAdapter
	 */
	static class LocalPagerAdapter extends PagerAdapter implements
			ViewPager.OnPageChangeListener {

		private final ViewPager viewPager;
		private MenuItem templateMenu, stopwatchMenu;
        private final ClassicHistoryMenu historyMenu;
		private final EnumMap<NavSection, Fragment> fragments = new EnumMap<>(NavSection.class);
        private final PageParam[] pages;
        private final android.app.FragmentManager manager;
		private int currentPageIndex = 0;

		LocalPagerAdapter(MainActivity activity, ViewPager pager, PageParam[] pages) {
            historyMenu = new ClassicHistoryMenu(activity);
            this.pages = pages;
            manager = activity.getFragmentManager();
            for (Fragment fragment : manager.getFragments()) {
                if (!(fragment instanceof PageFragment)) continue;
                // Several tools share a fragment class. Match their individual stable tags.
                if (java.util.Arrays.stream(pages).noneMatch(p -> p.tag().equals(fragment.getTag())))
                    manager.beginTransaction().remove(fragment).commitNow();
                else if (!fragment.isDetached())
                    manager.beginTransaction().detach(fragment).commitNow();
            }
			// pager
			this.viewPager = pager;
			this.viewPager.setAdapter(this);
			this.viewPager.setOnPageChangeListener(this);
		}

		public void newDay(String sender) {
			for (Fragment fragment : fragments.values()) {
				if (fragment instanceof PageFragment)
					((PageFragment) fragment).onNewDay();
			}
			if (UserLog.isEnabled())
				UserLog.log(getClass(), "newDay", "sender = " + sender);
		}

		public void checkPageIndex(int index) {
			if (!isValidPageIndex(index))
				throw new IndexOutOfBoundsException("Invalid index " + index + ", size is "
						+ pages.length);
		}

		public boolean isValidPageIndex(int index) {
			return (index >= 0 && index < pages.length);
		}

		public boolean isValidCurrentPageIndex() {
			return isValidPageIndex(currentPageIndex);
		}

		public int getCurrentPageIndex() {
			return currentPageIndex;
		}

		public void setCurrentPageIndex(int value) {
			newCurrentPageIndex(value, true);
		}

		private void newCurrentPageIndex(int value, boolean updatePager) {
			if (value < 0)
				value = 0;
			else if (value >= pages.length)
				value = pages.length - 1;
			currentPageIndex = value;
            if (updatePager) viewPager.setCurrentItem(value, false);
            Context context = viewPager.getContext();
            if (!UiSettings.expressive(context)) pages[value].section.select(context);
			updateMenu();
		}

		public Fragment getCurrentFragment() {
			if (isValidCurrentPageIndex())
				return fragments.get(pages[getCurrentPageIndex()].section);
			else
				return null;
		}

		public PageParam getCurrentParam() {
			if (isValidCurrentPageIndex())
				return pages[getCurrentPageIndex()];
			else
				return null;
		}

		public CharSequence getPageTitle(int position) {
	        return viewPager.getContext().getText(pages[position].section.title);
	    }

        private void updateMenu() {
            if (templateMenu != null)
                templateMenu.setVisible(pages[currentPageIndex].canTemplate);
            if (stopwatchMenu != null)
                stopwatchMenu.setVisible(pages[currentPageIndex] == PageParam.STOPWATCH);
            historyMenu.activate(pages[currentPageIndex] == PageParam.STOPWATCH);
        }

        public void setOptionsMenu(Menu menu) {
            templateMenu = menu.findItem(R.id.action_template);
            stopwatchMenu = menu.findItem(R.id.action_stopwatch_face);
            historyMenu.attach(menu);
            updateMenu();
        }

		@Override public boolean isViewFromObject(View view, Object item) {
            return ((Fragment) item).getView() == view;
        }

        @Override public Object instantiateItem(ViewGroup container, int position) {
            PageParam page = pages[position];
            String tag = page.tag();
            Fragment fragment = manager.findFragmentByTag(tag);
            if (fragment == null) {
                fragment = page.tool == null
                        ? Fragment.instantiate(container.getContext(), page.fragmentClass.getName())
                        : ClassicToolFragment.create(page.tool);
                manager.beginTransaction().add(container.getId(), fragment, tag).commitNowAllowingStateLoss();
            } else if (fragment.isDetached()) {
                manager.beginTransaction().attach(fragment).commitNowAllowingStateLoss();
            }
            select(fragment, position == currentPageIndex);
            fragments.put(page.section, fragment);
            return fragment;
        }

        private void select(Fragment fragment, boolean selected) {
            fragment.setMenuVisibility(selected);
            if (fragment.getUserVisibleHint() != selected) fragment.setUserVisibleHint(selected);
            if (fragment instanceof ClassicToolFragment clock) clock.setPrimaryPage(selected);
        }

        @Override public void setPrimaryItem(ViewGroup container, int position, Object item) {
            for (Fragment fragment : fragments.values()) select(fragment, fragment == item);
        }

        @Override public void destroyItem(ViewGroup container, int position, Object item) {
            manager.beginTransaction().detach((Fragment)item).commitNowAllowingStateLoss();
            fragments.remove(pages[position].section);
        }

        @Override
		public int getCount() {
			return pages.length;
		}

		/*
		 * @see androidx.viewpager.widget.ViewPager
		 */
		@Override
		public void onPageScrollStateChanged(int state) {}

		@Override
		public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {}

		@Override
		public void onPageSelected(int position) {
			newCurrentPageIndex(position, false);
		}

	}

	private void testOdnako() {
		// test1();
		//testFormatDateRange();
		testgetRelativeDateTimeString();
	}

	void test1() {

		long millis;// = android.R.string.dialog_alert_title;
		long currentMillis = System.currentTimeMillis();
		Date date;

		final String formatString =
				"yyyy-MM-dd HH:mm:ssZ 1E 2EE 3EEE 4EEEE 5EEEEE 6EEEEEE 1c 2cc 3ccc 4cccc 5ccccc 6cccccc";

		SimpleDateFormat formatter = new SimpleDateFormat(formatString);
		formatter.setTimeZone(TimeZone.getTimeZone("UTC"));

		millis = System.currentTimeMillis();
		date = new Date(millis);
		Log.d("*************  " + millis + ", " + TimeUnit.MILLISECONDS.toDays(millis));
		Log.d(formatter.format(date));
		Log.d(UserLog.getMillisText(millis));

		millis = date.getTime() + DateUtils.MINUTE_IN_MILLIS;
		Log.d("************* " + millis + ", " + TimeUnit.MILLISECONDS.toDays(millis));
		Log.d(formatter.format(date));
		Log.d(UserLog.getMillisText(millis));
		Log.d("*************");

		Log.d((String) DateUtils.getRelativeTimeSpanString(millis, currentMillis, 0));
		Log.d((String) DateUtils.getRelativeTimeSpanString(currentMillis, millis, 0));

		Log.d("************* Locale Default *************");
		Log.d(formatter.format(new Date(0)));
		Log.d(formatter.format(date));
		Log.d("************* Locale US *************");
		formatter = new SimpleDateFormat(formatString, Locale.US);
		Log.d(formatter.format(new Date(0)));
		Log.d(formatter.format(date));
		Log.d("************* Locale US + UTC *************");
		formatter = new SimpleDateFormat(formatString, Locale.US);
		formatter.setTimeZone(TimeZone.getTimeZone("UTC"));
		Log.d(formatter.format(new Date(0)));
		Log.d(formatter.format(date));
	}

	void testFormatDateRange() {
		
        // No date-range test code runs here.






















	}

	void testgetRelativeDateTimeString() {
		
		long startMillis = 0;
		try {
			startMillis = new SimpleDateFormat("yyyy-MM-dd").parse("2015-08-16").getTime();
		} catch (Exception e) { }
		
		long currentMillis = System.currentTimeMillis();

		Log.d("*********************"); 
		Log.d("1. " + DateUtils.getRelativeDateTimeString(this, 
				startMillis, 
				DateUtils.MINUTE_IN_MILLIS, 
				DateUtils.WEEK_IN_MILLIS,
				DateUtils.FORMAT_ABBREV_RELATIVE));
		Log.d("2. " + DateUtils.getRelativeTimeSpanString(startMillis)); 
		Log.d("3. " + DateUtils.getRelativeTimeSpanString(startMillis, currentMillis, 
			DateUtils.YEAR_IN_MILLIS, 
			DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_ABBREV_MONTH)); 
		Log.d("4. " + DateUtils.getRelativeTimeSpanString(this, startMillis)); 
		Log.d("5. " + DateUtils.getRelativeTimeSpanString(this, startMillis, false)); 
		Log.d("6. " + DateUtils.getRelativeTimeSpanString(this, startMillis, true)); 

	}

}