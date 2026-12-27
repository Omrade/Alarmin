package com.gmail.sikambr.alarmius.tables;

public interface CustomTable {

	public interface Columns {
		public static final String ID = "_id";
		public static final String NAME = "name";
		public static final String LOCK_FLAG = "lock_flag";
		public static final String INSERT_DATETIME = "insert_datetime";
	}

	public interface Constraints {
		public static final int VALUE_BOOLEAN_TRUE = 1;
		public static final long VALUE_INVALID_ID = -1;
		public static final long VALUE_INSERT_ID = -1;
		public static final long VALUE_TEMPLATE_ID = 0;

		public static final int LOCK_FLAG_DEFAULT = 0;
		
		/*
		 * CustomParams
		 */
		public interface CustomParams {
			int adjustValue(int value);

			int getProgressMax();

			int convertValueToProgress(int value);

			int convertProgressToValue(int progress);
		}

		/*
		 * IntStepParams
		 */
		public class IntStepParams implements CustomParams {
			final int min, max, step;
			final boolean smoothStart;
			public IntStepParams(int min, int max) {
				this(min, max, 1, false);
			}
			public IntStepParams(int min, int max, int step) {
				this(min, max, step, false);
			}
			public IntStepParams(int min, int max, int step, boolean smoothStart) {
				this.min = min;
				this.max = max;
				this.step = step;
				this.smoothStart = smoothStart;
			}

			@Override
			public int adjustValue(int value) {
				if (value < min)
					value = min;
				else if (value > max)
					value = max;
				if (!smoothStart || value > step)
					value = ((int) Math.round(value / step)) * step;
				return value;
			}

			@Override
			public int getProgressMax() {
				int progressMax = (max - min) / step;
				if (smoothStart)
					progressMax += (step - 1);
				return progressMax;
			}		

			@Override
			public int convertValueToProgress(int value) {
				int progress = adjustValue(value) - min;
				if (!smoothStart || progress > step) {
					progress /= step;
					if (smoothStart)
						progress += step - 1;
				}
				return progress;
			}

			@Override
			public int convertProgressToValue(int progress) {
				if (progress < 0) 
					progress = 0;
				else if (progress > getProgressMax()) 
					progress = getProgressMax();
				int value = progress;
				if (!smoothStart || value >= step) {
					if (smoothStart)
						value -= (step - 1);
					value *= step;
				}
				return value + min;
			}
		}

		/*
		 * IntArrayParams
		 */		
		public class IntArrayParams implements CustomParams {
			final int[] array;
			IntArrayParams(int[] array) {
				this.array = array;
			}

			@Override
			public int adjustValue(int value) {
				for (int i : array)
					if (value <= i)
						return i;
				return array[array.length-1];
			}

			@Override
			public int getProgressMax() {
				return array.length - 1;
			}		

			@Override
			public int convertValueToProgress(int value) {
				for (int i = 0; i < array.length; i++)
					if (value <= array[i])
						return i;
				return getProgressMax();
			}

			@Override
			public int convertProgressToValue(int progress) {
				if (progress < 0) 
					progress = 0;
				else if (progress > getProgressMax()) 
					progress = getProgressMax();
				return array[progress];
			}
		}

	}

}