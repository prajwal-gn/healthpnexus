const DATE = new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeZone: 'Asia/Kolkata' });

export const date = (value) => (value ? DATE.format(new Date(value)) : 'Date not recorded');
